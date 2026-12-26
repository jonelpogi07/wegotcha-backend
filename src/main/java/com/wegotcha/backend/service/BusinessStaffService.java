package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * Staff do the daily work for an owner, inside one business. Endpoints opt in one by one by calling {@link #actFor};
 * everything that does not call it still belongs to the owner alone.
 */
@Service
@RequiredArgsConstructor
public class BusinessStaffService {
    static final int MAX_STAFF = 20;
    public static final String ASK_OWNER = "Ask the owner to check this payment. They can confirm it, or let you confirm payments.";

    private final BusinessStaffRepository staffRepo;
    private final StaffActionRepository actionRepo;
    private final MerchantRepository merchantRepo;
    private final ServiceProviderRepository providerRepo;
    private final PropertyRepository propertyRepo;
    private final UserRepository userRepo;
    private final CurrentUser currentUser;
    private final NotificationService notifications;

    public record Business(String name, User owner) {}
    /** email only for the owner; the name appears once the person accepts, so an invite cannot be used to look people up. */
    public record StaffRow(Long id, String email, String name, boolean active, boolean canConfirmPayments) {}
    public record ActionRow(Long id, String who, String action, LocalDateTime at) {}
    public record Workplace(Long id, BusinessKind kind, Long businessId, String name, String ownerName, boolean active,
                            boolean canConfirmPayments, Boolean open) {}

    // ---- acting for the owner ----

    public boolean works(BusinessKind kind, Long businessId, User user) {
        return user != null && businessId != null
                && staffRepo.existsByKindAndBusinessIdAndUserIdAndActiveTrue(kind, businessId, user.getId());
    }

    /**
     * The owner when the caller is the owner or active staff, otherwise null.
     * {@code others} are the people on the other side (client, guest, rider): nobody may be both.
     */
    public User actFor(User caller, BusinessKind kind, Long businessId, User owner, boolean payment, User... others) {
        if (owner.getId().equals(caller.getId())) return owner;
        BusinessStaff s = staffRepo.findByKindAndBusinessIdAndUserId(kind, businessId, caller.getId())
                .filter(BusinessStaff::isActive).orElse(null);
        if (s == null || caller.getIdVerifiedAt() == null) return null;
        for (User other : others) {
            if (other != null && other.getId().equals(caller.getId())) {
                throw forbidden("You are the customer or rider here. Ask the owner or other staff to do this.");
            }
        }
        if (payment && !s.isCanConfirmPayments()) throw forbidden(ASK_OWNER);
        return owner;
    }

    /** {@link #actFor} for a service booking: the provider's owner, or null. */
    public User serviceOwner(User caller, JobPost job) {
        if (job == null || job.getSourceType() != GigSourceType.SERVICE || job.getTargetProviderId() == null) return null;
        return providerRepo.findById(job.getTargetProviderId())
                .map(p -> actFor(caller, BusinessKind.SERVICE, p.getId(), p.getOwner(), false, job.getPoster())).orElse(null);
    }

    public List<User> activeStaff(BusinessKind kind, Long businessId) {
        return staffRepo.findByKindAndBusinessIdAndActiveTrue(kind, businessId).stream().map(BusinessStaff::getUser).toList();
    }

    public java.util.Set<Long> workplaces(User user, BusinessKind kind) {
        return staffRepo.findByUserIdAndKindAndActiveTrue(user.getId(), kind).stream().map(BusinessStaff::getBusinessId)
                .collect(java.util.stream.Collectors.toSet());
    }

    /** The business is gone, so nobody works there any more. */
    @Transactional
    public void forget(BusinessKind kind, Long businessId) { staffRepo.deleteByKindAndBusinessId(kind, businessId); }

    @Transactional
    public void forgetPerson(Long userId) { staffRepo.deleteByUserId(userId); }

    /** Records what a staff member did. Nothing is recorded for the owner. */
    @Transactional
    public void log(User caller, BusinessKind kind, Long businessId, User owner, String action) {
        if (owner.getId().equals(caller.getId())) return;
        actionRepo.save(StaffAction.builder().kind(kind).businessId(businessId).user(caller).action(action).build());
    }

    /** The staff copy of an alert the owner gets. The person who caused it is skipped. */
    @Transactional
    public void alertStaff(BusinessKind kind, Long businessId, User actor, NotificationType type, String title, String body, String key) {
        if (businessId == null) return;
        String forStaff = body.replace("your GCash", "the owner's GCash"); // the alert was written to the owner
        for (User u : activeStaff(kind, businessId)) {
            notifications.notify(u, actor, type, title, forStaff, link(kind, businessId), key);
        }
    }

    public static String link(BusinessKind kind, Long businessId) {
        return "/work/" + kind.name().toLowerCase(java.util.Locale.ROOT) + "/" + businessId;
    }

    /** Staff cannot order from, book, deliver for or rate the place they work at, same as the owner. */
    public void refuseOwnWorkplace(BusinessKind kind, Long businessId, User user) {
        if (works(kind, businessId, user)) throw conflict("You work at this business, so you cannot do this.");
    }

    // ---- the owner's list ----

    private Business owned(BusinessKind kind, Long businessId) {
        Business b = find(kind, businessId);
        if (b == null || !b.owner().getId().equals(currentUser.requireNonAdmin().getId())) {
            throw forbidden("Only the owner can manage staff");
        }
        return b;
    }

    private Business find(BusinessKind kind, Long id) {
        return switch (kind) {
            case MERCHANT -> merchantRepo.findById(id).map(m -> new Business(m.getName(), m.getOwner())).orElse(null);
            case SERVICE -> providerRepo.findById(id).map(p -> new Business(p.getName(), p.getOwner())).orElse(null);
            case PROPERTY -> propertyRepo.findById(id).map(p -> new Business(p.getName(), p.getOwner())).orElse(null);
        };
    }

    @Transactional(readOnly = true)
    public List<StaffRow> list(BusinessKind kind, Long businessId) {
        owned(kind, businessId);
        return staffRepo.findByKindAndBusinessIdOrderById(kind, businessId).stream().map(BusinessStaffService::row).toList();
    }

    @Transactional(readOnly = true)
    public List<ActionRow> actions(BusinessKind kind, Long businessId) {
        owned(kind, businessId);
        return actionRepo.findTop50ByKindAndBusinessIdOrderByIdDesc(kind, businessId).stream()
                .map(a -> new ActionRow(a.getId(), fullName(a.getUser()), a.getAction(), a.getCreatedAt())).toList();
    }

    @Transactional
    public StaffRow add(BusinessKind kind, Long businessId, String email) {
        Business b = owned(kind, businessId);
        User person = userRepo.findFirstByEmailIgnoreCase(email == null ? "" : email.trim())
                .filter(u -> u.getRole() != Role.ADMIN && !Boolean.FALSE.equals(u.getEnabled()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No wegotcha account uses that email. Ask them to sign up first."));
        if (person.getId().equals(b.owner().getId())) throw conflict("You are the owner of this business");
        List<BusinessStaff> now = staffRepo.findByKindAndBusinessIdOrderById(kind, businessId);
        if (now.stream().anyMatch(s -> s.getUser().getId().equals(person.getId()))) throw conflict("You already added this person");
        if (now.size() >= MAX_STAFF) throw conflict("You can add up to " + MAX_STAFF + " staff");
        BusinessStaff s = staffRepo.save(BusinessStaff.builder().kind(kind).businessId(businessId).user(person).build());
        notifications.notify(person, b.owner(), NotificationType.ACCOUNT, "Join as staff",
                fullName(b.owner()) + " wants you to help run " + b.name() + ". Open My businesses to accept or decline.",
                "/profile/businesses", "staff-invite:" + s.getId());
        return row(s);
    }

    @Transactional
    public StaffRow allowPayments(Long staffId, boolean allowed) {
        BusinessStaff s = staffRepo.findById(staffId).orElseThrow(BusinessStaffService::notFound);
        owned(s.getKind(), s.getBusinessId());
        s.setCanConfirmPayments(allowed);
        return row(staffRepo.save(s));
    }

    // ---- the staff member's side ----

    @Transactional(readOnly = true)
    public List<Workplace> mine() {
        return staffRepo.findByUserIdOrderById(currentUser.requireNonAdmin().getId()).stream().map(s -> {
            Business b = find(s.getKind(), s.getBusinessId());
            if (b == null) return null;
            Boolean open = s.getKind() == BusinessKind.MERCHANT
                    ? merchantRepo.findById(s.getBusinessId()).map(Merchant::getIsOpen).orElse(null) : null;
            return new Workplace(s.getId(), s.getKind(), s.getBusinessId(), b.name(), fullName(b.owner()), s.isActive(),
                    s.isCanConfirmPayments(), open);
        }).filter(Objects::nonNull).toList();
    }

    @Transactional
    public void accept(Long staffId) {
        User me = currentUser.requireNonAdmin();
        BusinessStaff s = staffRepo.findById(staffId).filter(x -> x.getUser().getId().equals(me.getId()))
                .orElseThrow(BusinessStaffService::notFound);
        if (s.isActive()) return;
        if (me.getIdVerifiedAt() == null) throw forbidden("Verify your ID first. Open Profile, then Verify your ID.");
        s.setActive(true);
        staffRepo.save(s);
        Business b = find(s.getKind(), s.getBusinessId());
        if (b != null) notifications.notify(b.owner(), me, NotificationType.ACCOUNT, "Staff joined",
                fullName(me) + " can now help run " + b.name() + ".", "/profile/businesses", "staff-joined:" + s.getId());
    }

    /** The owner removes someone, or the person declines or leaves. Access ends at once. */
    @Transactional
    public void remove(Long staffId) {
        User me = currentUser.requireNonAdmin();
        BusinessStaff s = staffRepo.findById(staffId).orElseThrow(BusinessStaffService::notFound);
        if (!s.getUser().getId().equals(me.getId())) owned(s.getKind(), s.getBusinessId());
        staffRepo.delete(s);
    }

    /** Staff may open and close the store; everything else on the storefront is the owner's. */
    @Transactional
    public void setOpen(Long merchantId, boolean open) {
        User me = currentUser.requireNonAdmin();
        Merchant m = merchantRepo.findById(merchantId).orElseThrow(BusinessStaffService::notFound);
        if (actFor(me, BusinessKind.MERCHANT, merchantId, m.getOwner(), false) == null) throw forbidden("You do not work at this store");
        if (Boolean.valueOf(open).equals(m.getIsOpen())) return;
        m.setIsOpen(open);
        merchantRepo.save(m);
        log(me, BusinessKind.MERCHANT, merchantId, m.getOwner(), open ? "Opened the store" : "Closed the store");
    }

    private static StaffRow row(BusinessStaff s) {
        return new StaffRow(s.getId(), s.getUser().getEmail(), s.isActive() ? fullName(s.getUser()) : null, s.isActive(), s.isCanConfirmPayments());
    }

    static String fullName(User u) {
        return ((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim();
    }

    private static ResponseStatusException forbidden(String m) { return new ResponseStatusException(HttpStatus.FORBIDDEN, m); }
    private static ResponseStatusException conflict(String m) { return new ResponseStatusException(HttpStatus.CONFLICT, m); }
    private static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found"); }
}
