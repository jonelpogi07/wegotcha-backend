package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Invite codes and promo codes. Both pay GigCoins, once per real person. */
@Service
@RequiredArgsConstructor
public class InviteService {
    static final int DAYS_TO_ENTER = 30;
    private static final String PAGE = "/profile/invite";
    // Only one number in STEP is a real code, so a typing mistake does not credit a stranger.
    private static final long STEP = 7919, START = 1_000_003;

    private final InviteRepository invites;
    private final PromoCodeRepository promos;
    private final PromoRedemptionRepository redemptions;
    private final UserRepository users;
    private final GigCoinLedgerService ledger;
    private final NotificationService notifications;
    private final SystemSettingsService settings;
    private final AdminAuditService audit;

    static String codeOf(Long userId) {
        return Long.toString(userId * STEP + START, 36).toUpperCase(Locale.ROOT);
    }

    static Optional<Long> userOf(String code) {
        if (!code.matches("[0-9A-Z]{4,10}")) return Optional.empty();
        long n = Long.parseLong(code, 36) - START;
        return n > 0 && n % STEP == 0 ? Optional.of(n / STEP) : Optional.empty();
    }

    @Transactional(readOnly = true)
    public InviteDTO mine(User me) {
        SystemSettings s = settings.getOrCreate();
        List<Invite> sent = invites.findByInviterId(me.getId());
        List<Invite> paid = sent.stream().filter(i -> i.getPaidAt() != null).toList();
        return new InviteDTO(s.getInviteInviterCoins() + s.getInviteFriendCoins() > 0, codeOf(me.getId()), s.getInviteInviterCoins(),
            s.getInviteFriendCoins(), sent.size(), paid.size(), paid.stream().mapToInt(Invite::getInviterCoins).sum());
    }

    /** One box takes both kinds of code. Returns what to tell the person. */
    @Transactional
    public String enter(User user, String typed) {
        String code = typed.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        User me = users.findByIdForUpdate(user.getId()).orElseThrow(); // two quick taps go one after the other
        Optional<PromoCode> promo = promos.findForUse(code);
        return promo.isPresent() ? usePromo(me, promo.get()) : useInvite(me, code);
    }

    private String usePromo(User me, PromoCode p) {
        if (redemptions.existsByPromoIdAndUserId(p.getId(), me.getId())) throw refuse("You already used this code.");
        if (!Boolean.TRUE.equals(p.getActive()) || p.getUsed() >= p.getMaxUses()
            || (p.getLastDay() != null && p.getLastDay().isBefore(ManilaTime.today()))) throw refuse("This code has ended.");
        if (me.getIdVerifiedAt() == null) throw refuse("Verify your ID first, then enter this code again. Each person can use it once.");
        if (invites.hadAnotherAccount(me.getId())) throw refuse("Promo codes are for people with one wegotcha account only.");
        redemptions.save(PromoRedemption.builder().promoId(p.getId()).userId(me.getId()).coins(p.getCoins()).createdAt(ManilaTime.now()).build());
        p.setUsed(p.getUsed() + 1);
        ledger.creditUser(me, p.getCoins(), TransactionType.PROMO_CODE, "Promo code " + p.getCode(), null, "system");
        return "We added " + p.getCoins() + " GigCoins to your account.";
    }

    private String useInvite(User me, String code) {
        User inviter = userOf(code).flatMap(users::findById).filter(u -> Boolean.TRUE.equals(u.getEnabled()) && u.getRole() != Role.ADMIN)
            .orElseThrow(() -> refuse("We do not know this code. Check the letters and numbers."));
        SystemSettings s = settings.getOrCreate();
        if (s.getInviteInviterCoins() + s.getInviteFriendCoins() == 0) throw refuse("Invites are closed right now.");
        if (inviter.getId().equals(me.getId())) throw refuse("This is your own code. Send it to a friend.");
        if (invites.findByFriendId(me.getId()).isPresent()) throw refuse("You already entered a friend's code.");
        // The older account invites the newer one, so two friends cannot invite each other.
        if (inviter.getId() > me.getId() || me.getCreatedAt().isBefore(ManilaTime.now().minusDays(DAYS_TO_ENTER)))
            throw refuse("A friend's code works only in the first " + DAYS_TO_ENTER + " days of a new account.");
        invites.save(Invite.builder().inviterId(inviter.getId()).friendId(me.getId())
            .inviterCoins(s.getInviteInviterCoins()).friendCoins(s.getInviteFriendCoins()).createdAt(ManilaTime.now()).build());
        return s.getInviteFriendCoins() > 0
            ? "Code saved. You get " + s.getInviteFriendCoins() + " GigCoins after your ID is approved and your first order, gig or stay is finished."
            : "Code saved. Your friend gets GigCoins after your ID is approved and your first order, gig or stay is finished.";
    }

    @Scheduled(fixedRate = 1_800_000)
    @Transactional
    public void payEarned() {
        for (Invite i : invites.findEarned()) {
            if (invites.claim(i.getId(), ManilaTime.now()) == 0) continue;
            pay(i, i.getInviterId(), i.getInviterCoins(), "Your friend finished their first job or order");
            pay(i, i.getFriendId(), i.getFriendCoins(), "You joined with a friend's code");
        }
    }

    private void pay(Invite i, Long userId, int coins, String why) {
        if (coins == 0) return;
        User u = users.findByIdForUpdate(userId).orElseThrow();
        ledger.creditUser(u, coins, TransactionType.INVITE_BONUS, "Invite reward", null, "system");
        notifications.notify(u, null, NotificationType.WALLET, "You got " + coins + " GigCoins", why + ".", PAGE, "invite-paid:" + i.getId());
    }

    @Transactional
    public PromoCode create(PromoCodeRequest r) {
        String code = r.code().toUpperCase(Locale.ROOT);
        if (promos.existsByCode(code) || userOf(code).isPresent()) throw refuse("This code is already taken. Choose another one.");
        if (r.lastDay() != null && r.lastDay().isBefore(ManilaTime.today())) throw refuse("The last day is already over.");
        PromoCode p = promos.save(PromoCode.builder().code(code).coins(r.coins()).maxUses(r.maxUses()).lastDay(r.lastDay()).createdAt(ManilaTime.now()).build());
        audit.record("CREATE_PROMO_CODE", "PROMO_CODE", p.getId(), code + " coins=" + r.coins() + " maxUses=" + r.maxUses());
        return p;
    }

    @Transactional
    public PromoCode setActive(Long id, boolean active) {
        PromoCode p = promos.findById(id).orElseThrow();
        p.setActive(active);
        audit.record("SWITCH_PROMO_CODE", "PROMO_CODE", id, "active=" + active);
        return p;
    }

    /** For the account data download. */
    Map<String, Object> export(Long userId) {
        return Map.of("friendsInvited", invites.findByInviterId(userId).size(),
            "enteredAFriendsCode", invites.findByFriendId(userId).isPresent(),
            "promoCodesUsed", redemptions.findByUserId(userId).stream().map(r -> Map.of("gigCoins", r.getCoins(), "usedAt", r.getCreatedAt())).toList());
    }

    private static ResponseStatusException refuse(String why) {
        return new ResponseStatusException(HttpStatus.CONFLICT, why);
    }
}
