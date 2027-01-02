package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

import static com.wegotcha.backend.domain.MerchantOrderStatus.*;

/** Payment-first Partner Rider delivery: every method checks actor, then the transition map. */
@Service
@RequiredArgsConstructor
public class MerchantOrderService {
    private final MerchantOrderRepository orderRepo;
    private final MerchantRepository merchantRepo;
    private final CurrentUser currentUser;
    private final SystemSettingsService settings;
    private final DeliveryFeeCalculator feeCalculator;
    private final PartnerRiderService riders;
    private final CodPolicy codPolicy;
    private final GigCoinLedgerService ledger;
    private final UserRepository userRepo;
    private final BlockService blockService;
    private final NotificationService notifications;
    private final LowBalanceNotifier lowBalance;
    private final RiderDispatchNotifier dispatch;
    private final ReviewRepository reviewRepo;
    private final BusinessStaffService staff;
    private final MerchantProductRepository productRepo;
    private final OpenFees openFees;
    private final RiderDropRules drops;

    // ---- client ----

    @Transactional
    public MerchantOrderDTO place(CreateMerchantOrderRequest req) {
        if (!settings.isMerchantsEnabled()) throw conflict("Merchant gigs are currently disabled");
        requireRidersEnabled();
        PhoneCheckService.requirePhone(currentUser.requireNonAdmin());
        Merchant merchant = merchantRepo.findWithProductsById(req.getMerchantId()).orElseThrow();
        requireOrderable(merchant);
        User client = currentUser.requireNonAdmin();
        if (merchant.getOwner().getId().equals(client.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot order from your own store");
        }
        staff.refuseOwnWorkplace(BusinessKind.MERCHANT, merchant.getId(), client);
        if (blockService.isBlocked(client.getId(), merchant.getOwner().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot do this with a user you blocked, or who blocked you");
        }
        userRepo.findByIdForUpdate(client.getId());
        SystemSettingsService.requireFewWaiting(settings.getMaxWaitingOrders(), orderRepo.countByClientIdAndStatus(client.getId(), PENDING_MERCHANT), "orders");
        Map<Long, MerchantProduct> productsById = merchant.getProducts().stream()
                .collect(Collectors.toMap(MerchantProduct::getId, p -> p));
        Set<Long> selectedIds = new HashSet<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        List<OrderItem> items = new ArrayList<>();
        for (CreateOrderItemRequest item : req.getItems()) {
            if (!selectedIds.add(item.getProductId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each product may only appear once");
            }
            MerchantProduct product = productsById.get(item.getProductId());
            if (product == null || !Boolean.TRUE.equals(product.getInStock())) {
                throw conflict("A selected product is unavailable");
            }
            subtotal = subtotal.add(BigDecimal.valueOf(product.getPrice()).multiply(BigDecimal.valueOf(item.getQuantity())));
            items.add(new OrderItem(product.getId(), product.getName(), item.getQuantity(), product.getPrice(), item.getNotes()));
        }
        double itemSubtotal = subtotal.setScale(2, RoundingMode.HALF_UP).doubleValue();
        GeoUtil.requireValidPin(req.getDropoff().getLat(), req.getDropoff().getLng(), true);
        if (!riders.hasCoverage(merchant.getLat(), merchant.getLng())) throw conflict("No riders serve this area yet");
        DeliveryQuoteDTO quote = feeCalculator.quote(merchant.getLat(), merchant.getLng(),
                req.getDropoff().getLat(), req.getDropoff().getLng());
        int percent = ServiceFee.percent(merchant.getCompletionFeePercent());
        int fee = ServiceFee.amount(itemSubtotal, percent);
        if (req.getPaymentMethod() == RiderPaymentMethod.COD) {
            codPolicy.requireAllowed(client, itemSubtotal + fee + quote.getDeliveryFee());
        }
        int balance = merchant.getOwner().getGigCoins() == null ? 0 : merchant.getOwner().getGigCoins();
        if (fee + openFees.of(merchant.getOwner().getId(), 0L) > balance) {
            lowBalance.refused(merchant.getOwner(), "orders", "A customer tried to order from " + merchant.getName());
            throw conflict("This store can't take orders right now");
        }
        LocalDateTime now = ManilaTime.now();
        MerchantOrder order = orderRepo.save(MerchantOrder.builder()
                .merchant(merchant).client(client).items(items)
                .itemSubtotal(itemSubtotal).feePercent(percent).feeGigCoins(fee).serviceFee((double) fee)
                .barangay(java.util.Objects.requireNonNullElse(req.getBarangay(), "").trim())
                .city(java.util.Objects.requireNonNullElse(req.getCity(), "").trim()).landmark(req.getLandmark())
                .dropoffLat(req.getDropoff().getLat()).dropoffLng(req.getDropoff().getLng())
                .dropoffLabel(req.getDropoff().getLabel())
                .paymentMethod(req.getPaymentMethod())
                .distanceKm(quote.getDistanceKm()).distanceEstimated(quote.isDistanceEstimated())
                .deliveryFee(quote.getDeliveryFee())
                .status(PENDING_MERCHANT).statusChangedAt(now)
                .merchantDeadline(now.plusMinutes(settings.getOrCreate().getMerchantResponseMinutes()))
                .build());
        notifyMerchant(order, client, "New order",
                "A new order was placed at " + merchant.getName() + ". Confirm or reject it in time.",
                "order-placed:" + order.getId());
        return toDto(order, client);
    }

    @Transactional
    public MerchantOrderDTO cancelByClient(Long id) {
        User client = currentUser.requireNonAdmin();
        MerchantOrder o = lock(id);
        if (!o.getClient().getId().equals(client.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the client can cancel this order");
        }
        if (o.getPaymentSubmittedAt() != null) throw conflict("You've already paid. Report the order instead of cancelling");
        if (o.getResumeStatus() != null) throw conflict("The store already started your order, so it can't be cancelled");
        move(o, CANCELLED);
        if (o.paymentRefused()) toAdminAsDispute(o);
        notifyMerchant(o, client, "Order cancelled", "The customer cancelled order #" + o.getId() + ".", "order-cancelled:" + o.getId());
        if (o.getRider() != null) {
            notifyRider(o, client, "Order cancelled", "Order #" + o.getId() + " was cancelled by the customer.", "order-cancelled:" + o.getId());
        }
        return toDto(orderRepo.save(o), client);
    }

    @Transactional
    public MerchantOrderDTO submitPayment(Long id, SubmitPaymentRequest req) {
        User client = currentUser.requireNonAdmin();
        MerchantOrder o = lock(id);
        if (!o.getClient().getId().equals(client.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the client can pay this order");
        }
        // A released order is back in SEARCHING_RIDER with no rider: nothing may attach to it.
        if (o.getStatus() != PENDING_PAYMENT || o.getRider() == null) throw conflict("This order isn't waiting for payment");
        if (o.getPaymentSubmittedAt() != null) throw conflict("Payment was already submitted");
        if (o.getPaymentDeadline() != null && !ManilaTime.now().isBefore(o.getPaymentDeadline())) {
            throw conflict("The payment window has passed");
        }
        UploadUrl.requireUploadUrl(req.getProofUrl(), true);
        o.setReferenceNumber(req.getReferenceNumber().trim());
        o.setProofUrl(req.getProofUrl());
        o.setPaymentSubmittedAt(ManilaTime.now());
        notifyMerchant(o, client, "Payment sent",
                "The customer says they paid order #" + o.getId() + ". Check your GCash and confirm it.",
                "order-paid:" + o.getId() + ":" + o.getNotReceivedCount());
        return toDto(orderRepo.save(o), client);
    }

    // ---- merchant ----

    @Transactional
    public MerchantOrderDTO confirm(Long id) {
        MerchantOrder o = lockOwned(id, false, "Accepted");
        // The map alone would let PENDING_PAYMENT -> SEARCHING_RIDER through (that edge is for release only).
        requirePendingMerchant(o);
        if (o.getMerchantDeadline() != null && !ManilaTime.now().isBefore(o.getMerchantDeadline())) {
            throw conflict("This order has expired");
        }
        openFees.requireNothingOwed(owner(o).getId());
        move(o, SEARCHING_RIDER);
        o.setSearchStartedAt(o.getStatusChangedAt());
        o.setRingWidenedAt(null);
        notifyClient(o, owner(o), "Order accepted", merchantName(o) + " accepted your order. We're finding a rider.",
                "order-searching:" + o.getId());
        dispatch.dispatch(o);
        return toDto(orderRepo.save(o), owner(o));
    }

    @Transactional
    public MerchantOrderDTO reject(Long id, String reason) {
        MerchantOrder o = lockOwned(id, false, "Declined");
        requirePendingMerchant(o);
        move(o, REJECTED_BY_MERCHANT);
        o.setDeclineReason(reason.trim());
        notifyClient(o, owner(o), "Order declined", merchantName(o) + " declined your order: " + o.getDeclineReason(),
                "order-rejected:" + o.getId());
        return toDto(orderRepo.save(o), owner(o));
    }

    @Transactional
    public MerchantOrderDTO ready(Long id) {
        MerchantOrder o = lockOwned(id, false, "Marked ready:");
        move(o, READY_FOR_PICKUP);
        notifyRider(o, owner(o), "Order ready", "Order #" + o.getId() + " is ready for rider pickup.", "order-ready:" + o.getId());
        notifyClient(o, owner(o), "Order ready", merchantName(o) + " finished your order. Your rider is picking it up.", "order-ready:" + o.getId());
        return toDto(orderRepo.save(o), owner(o));
    }

    // ---- rider ----

    @Transactional
    public MerchantOrderDTO accept(Long id) {
        User user = currentUser.requireNonAdmin();
        PartnerRider rider = riders.requireActiveRider(user);
        CurrentUser.requireIdVerified(user);
        CurrentUser.requireNotPaused(user);
        MerchantOrder o = orderRepo.findById(id).orElseThrow(this::notFound);
        if (o.getClient().getId().equals(user.getId()) || o.getMerchant().getOwner().getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can't take your own order");
        }
        staff.refuseOwnWorkplace(BusinessKind.MERCHANT, o.getMerchant().getId(), user);
        // Same words as losing the race: a block is never told to the other side.
        if (blockService.isBlocked(user.getId(), o.getClient().getId()) || blockService.isBlocked(user.getId(), o.getMerchant().getOwner().getId())) {
            throw conflict("Another rider took this");
        }
        drops.requireMayTake(user.getId(), id);
        SystemSettings s = settings.getOrCreate();
        // shortcut: count-then-claim can let one rider's two simultaneous accepts both pass; a per-rider lock if that matters.
        if (orderRepo.countActiveForRider(rider.getId()) >= s.getRiderMaxActiveOrders()) {
            throw conflict("Finish your current order before taking another");
        }
        boolean resumed = o.getResumeStatus() != null; // paid or cooking already, so nobody pays again
        boolean cod = o.getPaymentMethod() == RiderPaymentMethod.COD;
        MerchantOrderStatus next = resumed ? o.getResumeStatus() : cod ? PREPARING : PENDING_PAYMENT;
        OrderTransitions.require(OrderTransitions.MERCHANT, SEARCHING_RIDER, next);
        LocalDateTime now = ManilaTime.now();
        int won = orderRepo.claim(id, rider, next, cod || resumed ? null : now.plusMinutes(s.getPaymentWindowMinutes()), now);
        if (won == 0) throw conflict("Another rider took this");
        MerchantOrder claimed = orderRepo.findById(id).orElseThrow(this::notFound);
        claimed.setUpdatedAt(now); // claim() skips OrderSaved; this makes a normal save, so the progress bar moves
        if (resumed) {
            String key = "order-rider-ok:" + id + ":" + now;
            notifyClient(claimed, user, "Rider found", "A new rider took your order. You don't need to pay again.", key);
            notifyMerchant(claimed, user, "Rider found", "A new rider took order #" + id + ".", key);
            return toDto(claimed, user);
        }
        notifyClient(claimed, user, "Rider found", cod
                ? "A rider accepted your order. Pay in cash on delivery."
                : claimed.paymentRefused() // may have paid already: never tell them to pay again
                ? "A new rider took your order. Check the GCash reference and send the proof again within " + s.getPaymentWindowMinutes() + " minutes."
                : "A rider accepted your order. Send your payment within " + s.getPaymentWindowMinutes() + " minutes.",
                (cod ? "order-rider-ok:" : "order-rider:") + id + ":" + now);
        if (cod) {
            notifyMerchant(claimed, user, "Start preparing", "A rider accepted order #" + id + ". Start preparing it.",
                    "order-prepare:" + id);
        } else {
            notifyMerchant(claimed, user, "Rider found", "A rider accepted order #" + id + ". Waiting for the customer's payment.",
                    "order-rider-store:" + id + ":" + now);
        }
        return toDto(claimed, user);
    }

    @Transactional
    public MerchantOrderDTO drop(Long id) {
        User user = currentUser.requireNonAdmin();
        MerchantOrder o = lockRiderOrder(id, user);
        if (o.getStatus() == PENDING_PAYMENT && o.getPaymentSubmittedAt() != null) {
            throw conflict("The store is checking the payment. You can hand the order back after that");
        }
        if (o.getStatus() == PICKED_UP) throw conflict("You already have this order, so you can't hand it back");
        if (o.getRiderFeePaidAt() != null) throw conflict("The store already gave you the delivery fee, so you can't hand the order back");
        release(o);
        notifyClient(o, user, "Finding a new rider", "Your rider dropped the order. We're finding another one.",
                "order-dropped:" + id + ":" + o.getStatusChangedAt());
        notifyMerchant(o, user, "Rider dropped", "The rider dropped order #" + id + ". We're finding another one.",
                "order-dropped:" + id + ":" + o.getStatusChangedAt());
        dispatch.dispatch(o);
        return toDto(orderRepo.save(o), user);
    }

    /** The order leaves this rider, who cannot take it again, and looks for the next one. */
    private void release(MerchantOrder o) {
        drops.record(o.getRider().getUser().getId(), o);
        o.setRiderFeeReportedAt(null);
        o.setRiderFeeUnpaidFlaggedAt(null);
        clearFeeFlag(o);
        if (RIDER_NOT_THERE.equals(o.getFlagReason())) clearDispute(o);
        RiderOrderReleaserImpl.returnToSearch(o);
    }

    /** The rider never came: the store asks for another one after it reported that, an admin any time before pickup. */
    @Transactional
    public MerchantOrderDTO replaceRider(Long id) {
        User caller = currentUser.get();
        boolean admin = caller.getRole() == Role.ADMIN;
        MerchantOrder o = lock(id);
        User store = admin ? null : staff.actFor(currentUser.requireNonAdmin(), BusinessKind.MERCHANT, o.getMerchant().getId(), owner(o), false, o.getClient());
        if (!admin && store == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the store or an admin can do this");
        if (o.getRider() == null) throw conflict("This order has no rider");
        if (o.getStatus() != PENDING_PAYMENT && o.getStatus() != PREPARING && o.getStatus() != READY_FOR_PICKUP) {
            throw conflict("The rider already has this order, so it can't go to another one");
        }
        if (!admin && (o.getStatus() != READY_FOR_PICKUP || o.getFlaggedAt() == null || !RIDER_NOT_THERE.equals(o.getFlagReason()))) {
            throw conflict("Report that the rider is not there first");
        }
        if (o.getStatus() == PENDING_PAYMENT && o.getPaymentSubmittedAt() != null) throw conflict("The store is checking the payment. Try again after that");
        boolean hadFee = o.getRiderFeePaidAt() != null;
        String fee = peso(o.getDeliveryFee() == null ? 0 : o.getDeliveryFee());
        notifyRider(o, caller, "Order given to another rider", "Order #" + id + " goes to another rider because you did not come for it."
                + (hadFee ? " Give the " + fee + " delivery fee back to the store." : ""), "order-replaced:" + id + ":" + o.getRider().getId());
        if (hadFee) {
            o.setRiderFeePaidAt(null); // the next rider needs it too
            notifyAdmins(NotificationType.ORDER, "Delivery fee to get back", "Order #" + id + " got a new rider. The first one, " + fullName(o.getRider().getUser())
                    + ", must give the " + fee + " delivery fee back to " + merchantName(o) + ".", "order-fee-back:" + id + ":" + o.getRider().getId());
        }
        release(o);
        if (admin && !CurrentUser.suspended(o.getClient()) && !CurrentUser.suspended(owner(o))) {
            clearDispute(o);
            o.setFlaggedAt(null); // stuck, or the rider was suspended: a new rider answers both
        }
        String key = "order-replaced:" + id + ":" + o.getStatusChangedAt();
        notifyClient(o, caller, "Finding a new rider", "Your rider did not come, so we're finding another one for order #" + id + ".", key);
        notifyMerchant(o, null, "Finding a new rider", "We're finding another rider for order #" + id + "."
                + (hadFee ? " Get the " + fee + " delivery fee back from the first rider and give it to the new one." : ""), key);
        dispatch.dispatch(o);
        if (store != null) logStaff(o, caller, "Asked for a new rider for");
        return toDto(orderRepo.save(o), admin ? caller : store);
    }

    /** The store confirms the client's money arrived. That is what starts cooking. */
    @Transactional
    public MerchantOrderDTO confirmPayment(Long id) {
        MerchantOrder o = lockOwned(id, true, "Confirmed the payment of");
        requirePaymentSubmitted(o);
        move(o, PREPARING);
        User user = currentUser.get();
        o.setPaymentConfirmedAt(o.getStatusChangedAt());
        o.setPaymentDeadline(null);
        notifyMerchant(o, user, "Start preparing", "Payment confirmed for order #" + id + ". Start preparing it.",
                "order-prepare:" + id);
        notifyClient(o, user, "Payment confirmed", merchantName(o) + " is preparing your order.", "order-preparing:" + id);
        return toDto(orderRepo.save(o), owner(o));
    }

    /** The store says the client's money did not arrive. Same rules as before, new actor. */
    @Transactional
    public MerchantOrderDTO notReceived(Long id) {
        MerchantOrder o = lockOwned(id, true, "Said the payment did not arrive for");
        requirePaymentSubmitted(o);
        User user = currentUser.get();
        int count = (o.getNotReceivedCount() == null ? 0 : o.getNotReceivedCount()) + 1;
        o.setNotReceivedCount(count);
        if (count == 1) {
            // The rider stays on the order; the client gets one more try with a fresh window.
            o.setPaymentSubmittedAt(null);
            o.setFirstReferenceNumber(o.getReferenceNumber());
            o.setFirstProofUrl(o.getProofUrl());
            o.setReferenceNumber(null);
            o.setProofUrl(null);
            o.setPaymentDeadline(ManilaTime.now().plusMinutes(settings.getOrCreate().getPaymentWindowMinutes()));
            notifyClient(o, user, "Payment not received",
                    "The store didn't receive your payment. Check your reference and resubmit.", "order-notreceived:" + id);
        } else {
            move(o, CANCELLED);
            toAdminAsDispute(o);
            notifyClient(o, user, "Order cancelled", "Payment couldn't be verified, so the order was cancelled. Admin was notified.",
                    "order-cancelled:" + id);
            notifyMerchant(o, user, "Order cancelled", "Order #" + id + " was cancelled: the payment couldn't be verified.",
                    "order-cancelled:" + id);
        }
        return toDto(orderRepo.save(o), owner(o));
    }

    /** An order with a refused payment ended: it stays in the admin list until someone settles who is right. */
    void toAdminAsDispute(MerchantOrder o) {
        o.setFlaggedAt(o.getStatusChangedAt());
        o.setFlagReason("PAYMENT_DISPUTE");
        for (User admin : userRepo.findByRole(Role.ADMIN)) {
            notifications.notify(admin, null, NotificationType.ORDER, "Payment problem",
                    "Order #" + o.getId() + " was cancelled. The client says they paid, but " + merchantName(o) + " did not receive it.",
                    "/admin?tab=orders&show=check", "order-payment-dispute:" + o.getId() + ":" + admin.getId());
        }
    }

    static final String DISPUTE_NOTE = " Admin was told about your payment. Keep your GCash receipt.";

    /** Only while the order is still at the store, so nobody can swap the photo after a complaint. */
    @Transactional
    public MerchantOrderDTO pickupPhoto(Long id, String photoUrl) {
        User user = currentUser.requireNonAdmin();
        MerchantOrder o = lockRiderOrder(id, user);
        if (o.getStatus() != READY_FOR_PICKUP) throw conflict("You can only add this photo at the store");
        UploadUrl.requireUploadUrl(photoUrl, true);
        o.setPickupPhotoUrl(photoUrl);
        return toDto(orderRepo.save(o), user);
    }

    // shortcut: a pickup without a photo is allowed, or an app that is not updated yet could not collect; require it once all are.
    @Transactional
    public MerchantOrderDTO pickedUp(Long id) {
        User user = currentUser.requireNonAdmin();
        MerchantOrder o = lockRiderOrder(id, user);
        // Cash on delivery already settles at the door; an online order needs the fee handed over first.
        if (o.getPaymentMethod() != RiderPaymentMethod.COD
                && o.getRiderFeePaidAt() == null && o.getRiderFeeReportedAt() == null) {
            throw conflict("The store must hand you the delivery fee first");
        }
        move(o, PICKED_UP);
        clearDispute(o);
        notifyClient(o, user, "Order on the way", "Your rider picked up your order from " + merchantName(o)
                        + ". When you get it, open the order and tap Show delivery code.",
                "order-picked-up:" + id);
        notifyMerchant(o, user, "Order picked up", "Order #" + id + " picked up. The rider is on the way to the client.",
                "order-picked-up:" + id);
        return toDto(orderRepo.save(o), user);
    }

    @Transactional
    public MerchantOrderDTO delivered(Long id) {
        User user = currentUser.requireNonAdmin();
        MerchantOrder o = lockRiderOrder(id, user);
        finishDelivery(o, user);
        return toDto(orderRepo.save(o), user);
    }

    private void finishDelivery(MerchantOrder o, User actor) {
        move(o, DELIVERED);
        o.setRiderDeliveredAt(ManilaTime.now());
        o.setDeliveredAt(o.getRiderDeliveredAt());
        o.setWaitStartedAt(null);
        o.setWaitSeenAt(null);
        o.setReturnStartedAt(null);
        clearDispute(o);
        chargeMerchantFee(o);
        String key = "order-delivered:" + o.getId();
        notifyClient(o, actor, "Order delivered", "Your order from " + merchantName(o) + " was delivered.", key);
        notifyMerchant(o, actor, "Order delivered", "Order #" + o.getId() + " was delivered to the client.", key);
        notifyRider(o, actor, "Delivery confirmed", "Order #" + o.getId() + " is complete.", key);
    }

    /** Admin settling a report: it did arrive. Everyone else needs the client's code. */
    @Transactional
    public MerchantOrderDTO confirmDelivered(Long id) {
        User caller = requireAdmin();
        MerchantOrder o = lock(id);
        if (o.getStatus() == DELIVERED) return toDto(o, caller);
        finishDelivery(o, caller);
        return toDto(orderRepo.save(o), caller);
    }

    @Transactional
    public MerchantOrderDTO reportNotDelivered(Long id) {
        User caller = currentUser.get();
        MerchantOrder o = lock(id);
        if (!o.getClient().getId().equals(caller.getId())) throw notFound();
        if (o.getStatus() != PICKED_UP) throw conflict("You can only report an order that is on the way");
        if (o.getReturnStartedAt() != null) throw conflict("Your rider waited for you, so the order is going back to the store");
        // A rider whose phone went quiet may not be there at all, so the client can speak up again.
        if (o.getWaitStartedAt() != null && !DoorWait.silent(o, ManilaTime.now())) throw conflict("Your rider is at your address now. Please meet them");
        if (!CLIENT_NOT_RECEIVED.equals(o.getFlagReason())) {
            o.setFlaggedAt(ManilaTime.now());
            o.setFlagReason(CLIENT_NOT_RECEIVED);
            String key = "order-not-delivered:" + id;
            String body = "The client says order #" + id + " did not arrive. Admin was told.";
            notifyMerchant(o, caller, "Order not received", body, key);
            notifyRider(o, caller, "Order not received", body, key);
            notifyAdmins(NotificationType.ORDER, "Order not received",
                    "Order #" + id + " from " + merchantName(o) + ": the client says it did not arrive.", key);
        }
        return toDto(orderRepo.save(o), caller);
    }

    /** The rider or the store says the other person is not there, or will not show their code. */
    @Transactional
    public MerchantOrderDTO reportNotThere(Long id, String photoUrl) {
        User caller = currentUser.requireNonAdmin();
        MerchantOrder o = lock(id);
        boolean isRider = o.getRider() != null && o.getRider().getUser().getId().equals(caller.getId());
        User store = isRider ? null : staff.actFor(caller, BusinessKind.MERCHANT, o.getMerchant().getId(), owner(o), false, o.getClient());
        if (!isRider && store == null) throw notFound();
        String reason;
        if (o.getStatus() == READY_FOR_PICKUP) reason = isRider ? STORE_NOT_THERE : RIDER_NOT_THERE;
        else if (o.getStatus() == PICKED_UP && isRider) reason = o.getReturnStartedAt() != null ? STORE_NOT_THERE : CLIENT_NOT_THERE;
        else throw conflict("You can't report this right now");
        // The first report stands until it is settled, but a store closed at the return is a new problem.
        if (!disputed(o) || (o.getReturnStartedAt() != null && !STORE_NOT_THERE.equals(o.getFlagReason()))) {
            LocalDateTime now = ManilaTime.now();
            if (STORE_NOT_THERE.equals(reason)) {
                Merchant m = o.getMerchant();
                requireNear(o.getRider(), m.getLat(), m.getLng(), "the store. You can report this only when you are there", now);
                if (photoUrl == null || photoUrl.isBlank()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Take a photo of the closed store first");
                }
                UploadUrl.requireUploadUrl(photoUrl, true);
                o.setNotTherePhotoUrl(photoUrl);
            }
            o.setFlaggedAt(now);
            o.setFlagReason(reason);
            String key = "order-not-there:" + id + ":" + reason + (o.getReturnStartedAt() == null ? "" : ":return");
            String body = "Order #" + id + ": the " + absent(reason) + " was reported as not there. Admin was told.";
            notifyClient(o, caller, "Order problem", body, key);
            notifyMerchant(o, caller, "Order problem", body, key);
            notifyRider(o, caller, "Order problem", body, key);
            notifyAdmins(NotificationType.ORDER, "Order problem", body, key);
            if (store != null) logStaff(o, caller, "Reported the rider as not there for");
        }
        return toDto(orderRepo.save(o), store != null ? store : caller);
    }

    // ---- the client is not at the door ----

    /** The rider is at the pin and nobody answers: the client is called and the clock starts. */
    @Transactional
    public MerchantOrderDTO startWait(Long id) {
        User user = currentUser.requireNonAdmin();
        MerchantOrder o = lockRiderOrder(id, user);
        if (o.getStatus() != PICKED_UP || o.getReturnStartedAt() != null) throw conflict("You can't do this right now");
        LocalDateTime now = ManilaTime.now();
        requireNear(o.getRider(), o.getDropoffLat(), o.getDropoffLng(), "the client's pin. Go to the pin first", now);
        if (o.getWaitStartedAt() == null || DoorWait.silent(o, now)) {
            o.setWaitStartedAt(now);
            notifyClient(o, user, "Your rider is here", "Your rider is at your address with order #" + id + ". Please meet them within "
                    + DoorWait.WAIT.toMinutes() + " minutes, or the order goes back to the store.", "order-waiting:" + id + ":" + now);
        }
        o.setWaitSeenAt(now);
        return toDto(orderRepo.save(o), user);
    }

    private static void requireNear(PartnerRider r, Double lat, Double lng, String place, LocalDateTime now) {
        if (r.getLastLat() == null || r.getLastLng() == null || r.getLocationUpdatedAt() == null
                || r.getLocationUpdatedAt().isBefore(now.minusMinutes(2))) {
            throw conflict("We can't see your location. Turn on GPS, keep wegotcha open and try again");
        }
        if (lat == null || lng == null) throw conflict("This order has no pin. Tell admin instead");
        double meters = GeoUtil.haversineKm(lat, lng, r.getLastLat(), r.getLastLng()) * 1000;
        if (meters > DoorWait.AT_PIN_METERS) {
            throw conflict("You are " + (meters < 1000 ? Math.round(meters) + " m" : String.format(Locale.US, "%.1f km", meters / 1000))
                    + " from " + place);
        }
    }

    @Transactional
    public MerchantOrderDTO startReturn(Long id) {
        User user = currentUser.requireNonAdmin();
        MerchantOrder o = lockRiderOrder(id, user);
        if (o.getStatus() != PICKED_UP) throw conflict("You can't do this right now");
        if (o.getReturnStartedAt() != null) return toDto(o, user);
        LocalDateTime now = ManilaTime.now();
        if (o.getWaitStartedAt() == null) throw conflict("Wait at the client's pin first");
        if (DoorWait.silent(o, now)) throw conflict("We lost your location, so the 15 minutes start again. Keep wegotcha open at the pin");
        if (now.isBefore(DoorWait.endsAt(o))) throw conflict("Wait the full 15 minutes at the client's pin first");
        o.setReturnStartedAt(now);
        String key = "order-returning:" + id;
        notifyClient(o, user, "Order going back", "Your rider waited 15 minutes, so order #" + id + " is going back to the store.", key);
        notifyMerchant(o, user, "Order coming back", "The client was not there. The rider is bringing order #" + id
                + " back. Check the items, then tap Items are back.", key);
        return toDto(orderRepo.save(o), user);
    }

    /** The store has the items again. The app holds no cash: it can only say who keeps what. */
    @Transactional
    public MerchantOrderDTO returned(Long id) {
        MerchantOrder o = lockOwned(id, false, "Took back");
        if (o.getStatus() != PICKED_UP || o.getReturnStartedAt() == null) throw conflict("This order is not coming back");
        User store = owner(o);
        // Not in OrderTransitions: only this step may end an order that was picked up.
        close(o, "The client was not there, so the order went back to the store.");
        o.setReturnedAt(o.getStatusChangedAt());
        String key = "order-returned:" + id;
        String body = "Order #" + id + " is back at the store because the client was not there. ";
        if (o.getPaymentMethod() == RiderPaymentMethod.COD) {
            String cash = peso(paidToStore(o));
            notifyClient(o, store, "Order returned", body + "Cash on delivery is off for you for 6 months.", key);
            notifyMerchant(o, store, "Order returned", body + "Give the rider back the " + cash + " they paid you.", key);
            notifyRider(o, store, "Order returned", body + "The store gives you back the " + cash + " you paid.", key);
        } else {
            String fee = peso(o.getDeliveryFee() == null ? 0 : o.getDeliveryFee());
            notifyClient(o, store, "Order returned", body + "Your payment is not returned.", key);
            notifyMerchant(o, store, "Order returned", body + "You keep the client's payment.", key);
            notifyRider(o, store, "Order returned", body + "You keep the " + fee + " delivery fee.", key);
        }
        return toDto(orderRepo.save(o), store);
    }

    // ---- an open order that cannot go on ----

    /** The store stops an order it accepted. Not after pickup: the food is gone by then. */
    @Transactional
    public MerchantOrderDTO cancelByStore(Long id, String reason) {
        MerchantOrder o = lockOwned(id, false, "Cancelled");
        if (o.getStatus() == PENDING_MERCHANT) throw conflict("Reject the order instead");
        if (!CAN_STOP.contains(o.getStatus())) throw conflict("You can't cancel this order anymore");
        cancelOpen(o, owner(o), "The store cancelled order #" + id + ": " + sentence(reason), reason.trim());
        return toDto(orderRepo.save(o), owner(o));
    }

    @Transactional
    public MerchantOrderDTO cancelByAdmin(Long id, String reason) {
        User admin = requireAdmin();
        MerchantOrder o = lock(id);
        if (!CAN_STOP.contains(o.getStatus()) && o.getStatus() != PENDING_MERCHANT && o.getStatus() != PICKED_UP) {
            throw conflict("This order is already closed");
        }
        cancelOpen(o, admin, "Admin cancelled order #" + id + ": " + sentence(reason), reason.trim());
        return toDto(orderRepo.save(o), admin);
    }

    /** The rider handed the order back and no other rider came. */
    void cancelNoRider(MerchantOrder o) {
        cancelOpen(o, null, "No new rider took order #" + o.getId() + ", so it was cancelled.", "No rider was found.");
        orderRepo.save(o);
    }

    private static final Set<MerchantOrderStatus> CAN_STOP = EnumSet.of(SEARCHING_RIDER, PENDING_PAYMENT, PREPARING, READY_FOR_PICKUP);

    private void cancelOpen(MerchantOrder o, User actor, String what, String reason) {
        boolean out = o.getStatus() == PICKED_UP;
        boolean paid = o.getPaymentMethod() != RiderPaymentMethod.COD && o.getPaymentSubmittedAt() != null;
        boolean refused = o.paymentRefused();
        if (CLIENT_NOT_THERE.equals(o.getFlagReason())) o.setFlagReason(null); // closing it as "not there" is another button, and stops cash on delivery
        close(o, reason);
        String key = "order-cancelled:" + o.getId();
        if (paid) { // stays in the admin list until someone checks that the client got the money back
            o.setFlaggedAt(o.getStatusChangedAt());
            o.setFlagReason(PAID_CANCELLED);
        } else if (refused) {
            toAdminAsDispute(o);
        }
        if (out) {
            // Who has the food and who pays is the admin's call, so these alerts name no amount.
            String body = what + " Admin will contact you about any payment.";
            notifyClient(o, actor, "Order cancelled", body, key);
            notifyMerchant(o, actor, "Order cancelled", body, key);
            notifyRider(o, actor, "Order cancelled", body, key);
            return;
        }
        double fee = o.getDeliveryFee() == null ? 0 : o.getDeliveryFee();
        String refund = peso(paidToStore(o) + fee);
        boolean riderHasFee = o.getRiderFeePaidAt() != null;
        notifyClient(o, actor, "Order cancelled", what + (paid ? " The store will return your " + refund + "." : refused ? DISPUTE_NOTE : " You don't need to pay."), key);
        // The owner must return money even when a staff member tapped the button, so nobody is left out as the actor.
        notifyMerchant(o, null, "Order cancelled", what + (paid ? " Return " + refund + " to the client." : "")
                + (riderHasFee ? " The rider must give back the " + peso(fee) + " delivery fee." : ""), key);
        notifyRider(o, actor, "Order cancelled", what + (riderHasFee ? " Give the " + peso(fee) + " delivery fee back to the store." : ""), key);
    }

    /** An admin turned the store off before it answered. The caller holds the order lock. */
    @Transactional
    void cancelUnanswered(MerchantOrder o) {
        if (o.getStatus() != PENDING_MERCHANT) return;
        cancelOpen(o, null, "Order #" + o.getId() + " was cancelled: " + SuspensionService.STORE_OFF, SuspensionService.STORE_OFF);
        orderRepo.save(o);
    }

    /** An admin suspended the client or the store. True when it was cancelled, false when it already started and waits for an admin. */
    @Transactional
    boolean stopForSuspension(MerchantOrder o) {
        boolean started = o.getResumeStatus() != null || (o.getStatus() != PENDING_MERCHANT && o.getStatus() != SEARCHING_RIDER && o.getStatus() != PENDING_PAYMENT);
        if (!started) cancelOpen(o, null, "Admin cancelled order #" + o.getId() + ": " + SuspensionService.WHY, SuspensionService.WHY);
        else markSuspended(o);
        orderRepo.save(o);
        return !started;
    }

    void markSuspended(MerchantOrder o) {
        if (o.getFlaggedAt() != null) return;
        o.setFlaggedAt(ManilaTime.now());
        o.setFlagReason("SUSPENDED");
    }

    private static void close(MerchantOrder o, String reason) {
        o.setStatus(CANCELLED);
        o.setStatusChangedAt(ManilaTime.now());
        o.setDeclineReason(reason);
        o.setFlaggedAt(null);
        o.setPaymentDeadline(null);
        o.setResumeStatus(null);
    }

    private static String sentence(String s) {
        String t = s.trim();
        return t.matches("(?s).*[.!?]") ? t : t + ".";
    }

    /** What the store got for the items: from the client's GCash, or from the rider at pickup. */
    private static double paidToStore(MerchantOrder o) {
        return (o.getItemSubtotal() == null ? 0 : o.getItemSubtotal()) + (o.getServiceFee() == null ? 0 : o.getServiceFee());
    }

    @Transactional
    public MerchantOrderDTO closeUndelivered(Long id) {
        User admin = requireAdmin();
        MerchantOrder o = lock(id);
        if ((o.getStatus() != PICKED_UP && o.getStatus() != READY_FOR_PICKUP) || !disputed(o)) {
            throw conflict("Nobody has reported this order");
        }
        String reason = o.getFlagReason();
        // Not in OrderTransitions: only an admin settling a dispute may cancel an order that was picked up.
        o.setStatus(CANCELLED);
        o.setStatusChangedAt(ManilaTime.now());
        boolean cash = o.getPaymentMethod() == RiderPaymentMethod.COD, clientAway = CLIENT_NOT_THERE.equals(reason);
        o.setFlaggedAt(null); // settled; the reason stays on record
        if (!cash && !clientAway) { // the client already paid: it stays in the admin list until someone checks the refund
            o.setFlaggedAt(o.getStatusChangedAt());
            o.setFlagReason(PAID_CANCELLED);
        }
        String key = "order-cancelled:" + id;
        if (!CLIENT_NOT_RECEIVED.equals(reason)) {
            // Who pays when somebody is not there is the admin's call, so these alerts name no amount.
            String closed = "Admin closed order #" + id + " because the " + absent(reason) + " was not there. Admin will contact you about any payment.";
            notifyClient(o, admin, "Order cancelled", closed + (cash && clientAway ? " Cash on delivery is off for you for 6 months." : ""), key);
            notifyMerchant(o, admin, "Order cancelled", closed, key);
            notifyRider(o, admin, "Order cancelled", closed, key);
            return toDto(orderRepo.save(o), admin);
        }
        String body = "Admin closed order #" + id + " because it did not arrive. ";
        // The rider had the order last, so the rider takes the loss. The app holds no cash: it can only say who pays whom.
        double toStore = paidToStore(o);
        double deliveryFee = o.getDeliveryFee() == null ? 0 : o.getDeliveryFee();
        if (o.getPaymentMethod() == RiderPaymentMethod.COD) {
            notifyClient(o, admin, "Order cancelled", body + "You don't need to pay.", key);
            notifyMerchant(o, admin, "Order cancelled", body + "Keep the " + peso(toStore) + " the rider paid you.", key);
            notifyRider(o, admin, "Order cancelled", body + "The " + peso(toStore) + " you paid the store will not be returned.", key);
        } else {
            String refund = peso(toStore + deliveryFee);
            String repay = peso(o.getRiderFeePaidAt() == null ? toStore : toStore + deliveryFee);
            notifyClient(o, admin, "Order cancelled", body + "The store will return your " + refund + ".", key);
            notifyMerchant(o, admin, "Order cancelled", body + "Return " + refund + " to the client. The rider must pay you " + repay + ".", key);
            notifyRider(o, admin, "Order cancelled", body + "Pay the store " + repay + ".", key);
        }
        return toDto(orderRepo.save(o), admin);
    }

    private void chargeMerchantFee(MerchantOrder o) {
        int fee = o.getFeeGigCoins() == null
                ? ServiceFee.amount(o.getItemSubtotal() == null ? 0 : o.getItemSubtotal(), o.getFeePercent())
                : o.getFeeGigCoins();
        if (fee <= 0) return;
        User owner = userRepo.findByIdForUpdate(owner(o).getId()).orElse(owner(o));
        String why = "Service fee for order #" + o.getId() + " (" + merchantName(o) + ")";
        ledger.chargeFee(owner, fee, TransactionType.COMPLETION_DEDUCTION_MERCHANT, why, null, "/orders/" + o.getId());
    }

    // ---- the store pays the rider at pickup ----

    /** The store confirms it handed the delivery fee to the rider in cash. */
    @Transactional
    public MerchantOrderDTO riderFeePaid(Long id) {
        MerchantOrder o = lockOwned(id, false, "Handed the delivery fee to the rider for");
        if (o.getPaymentMethod() == RiderPaymentMethod.COD) throw conflict("The rider collects cash on delivery for this order");
        if (o.getStatus() != READY_FOR_PICKUP) throw conflict("Hand the fee over when the rider collects the order");
        if (o.getRiderFeePaidAt() == null) {
            o.setRiderFeePaidAt(ManilaTime.now());
            clearFeeFlag(o);
            notifyRider(o, owner(o), "Delivery fee handed over",
                    "The store handed you the delivery fee for order #" + o.getId() + ".", "order-fee-paid:" + o.getId());
        }
        return toDto(orderRepo.save(o), owner(o));
    }

    /** The rider says the store did not hand the fee over. The food still moves; admin is told. */
    @Transactional
    public MerchantOrderDTO riderFeeReport(Long id) {
        User user = currentUser.requireNonAdmin();
        MerchantOrder o = lockRiderOrder(id, user);
        if (o.getStatus() != READY_FOR_PICKUP) throw conflict("Report this while the order is ready for pickup");
        if (o.getRiderFeePaidAt() == null && o.getRiderFeeReportedAt() == null) {
            o.setRiderFeeReportedAt(ManilaTime.now());
            notifyMerchant(o, user, "Delivery fee not handed over",
                    "The rider says they did not get the delivery fee for order #" + o.getId() + ". Admin was told.",
                    "order-fee-reported:" + o.getId());
            notifyAdmins(NotificationType.ORDER, "Delivery fee not paid to rider",
                    "Order #" + o.getId() + " at " + merchantName(o) + ": the rider says the store did not hand over the fee.",
                    "order-fee-reported:" + o.getId());
        }
        return toDto(orderRepo.save(o), user);
    }

    /** Admin queue: online orders where the store has not handed the fee over. */
    @Transactional(readOnly = true)
    public List<MerchantOrderDTO> unpaidRiderFees() {
        User admin = currentUser.get();
        return orderRepo.findUnpaidRiderFees().stream().map(o -> toDto(o, admin)).toList();
    }

    /** Admin records that the store says it already paid the rider. */
    @Transactional
    public MerchantOrderDTO markRiderFeePaid(Long id) {
        User admin = currentUser.get();
        if (admin.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admin can do this");
        }
        MerchantOrder o = lock(id);
        if (o.getRiderFeePaidAt() == null) o.setRiderFeePaidAt(ManilaTime.now());
        clearFeeFlag(o);
        return toDto(orderRepo.save(o), admin);
    }

    /** Admin has looked at a flagged order, so it leaves the queue. An open one that somebody reported must be settled instead. The reason stays on record. */
    @Transactional
    public MerchantOrderDTO markChecked(Long id) {
        User admin = requireAdmin();
        MerchantOrder o = lock(id);
        boolean open = o.getStatus() != DELIVERED && o.getStatus() != CANCELLED && o.getStatus() != EXPIRED
                && o.getStatus() != REJECTED_BY_MERCHANT;
        if (open && disputed(o)) throw conflict("Someone reported this order. Settle it first");
        o.setFlaggedAt(null);
        return toDto(orderRepo.save(o), admin);
    }

    @Transactional(readOnly = true)
    public Page<MerchantOrderDTO> adminList(String q, MerchantOrderStatus status, LocalDateTime from,
                                            LocalDateTime toExclusive, int page, int size) {
        User admin = requireAdmin();
        return toDtos(orderRepo.adminSearch(q, status, from, toExclusive, PageRequest.of(page, Math.min(size, 100))), admin);
    }

    private void notifyAdmins(NotificationType type, String title, String body, String key) {
        for (User admin : userRepo.findByRole(Role.ADMIN)) {
            notifications.notify(admin, null, type, title, body, "/admin", key + ":" + admin.getId());
        }
    }

    // ---- reads ----

    @Transactional(readOnly = true)
    public Page<MerchantOrderDTO> mine(int page, int size) {
        User client = currentUser.requireNonAdmin();
        return toDtos(orderRepo.findByClientIdOrderByCreatedAtDesc(client.getId(), PageRequest.of(page, Math.min(size, 50))), client);
    }

    @Transactional(readOnly = true)
    public MerchantOrderDTO get(Long id) {
        User viewer = currentUser.get();
        MerchantOrder o = orderRepo.findById(id).orElseThrow(this::notFound);
        boolean allowed = viewer.getRole() == Role.ADMIN
                || o.getClient().getId().equals(viewer.getId())
                || (o.getRider() != null && o.getRider().getUser().getId().equals(viewer.getId()));
        if (allowed) return toDto(o, viewer);
        User store = staff.actFor(viewer, BusinessKind.MERCHANT, o.getMerchant().getId(), owner(o), false);
        if (store == null) throw notFound();
        return toDto(o, store);
    }

    @Transactional(readOnly = true)
    /** The caller's own store, or with an id the store they work at. */
    public Page<MerchantOrderDTO> merchantOrders(int page, int size, Long merchantId) {
        User caller = currentUser.requireNonAdmin();
        Merchant m = merchantId == null ? merchantRepo.findByOwnerId(caller.getId()).orElse(null)
                : merchantRepo.findById(merchantId).orElseThrow(this::notFound);
        User owner = m == null ? null : staff.actFor(caller, BusinessKind.MERCHANT, m.getId(), m.getOwner(), false);
        if (m != null && owner == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not work at this store");
        PageRequest paging = PageRequest.of(page, Math.min(size, 50));
        if (m == null) return Page.empty(paging); // unpaged Page.empty() cannot be serialized (500)
        return toDtos(orderRepo.findByMerchantIdOrderByCreatedAtDesc(m.getId(), paging), owner);
    }

    private Page<MerchantOrderDTO> toDtos(Page<MerchantOrder> orders, User viewer) {
        Map<Long, String> pictures = productRepo.pictures(orders.getContent());
        return orders.map(o -> toDto(o, viewer, pictures));
    }

    /** The first ordered product that has a picture. */
    static String photo(MerchantOrder o, Map<Long, String> pictures) {
        if (o.getItems() == null) return null;
        return o.getItems().stream().map(OrderItem::getProductId).filter(Objects::nonNull).map(pictures::get)
                .filter(Objects::nonNull).findFirst().orElse(null);
    }

    public MerchantOrderDTO toDto(MerchantOrder o, User viewer) { return toDto(o, viewer, productRepo.pictures(List.of(o))); }

    private MerchantOrderDTO toDto(MerchantOrder o, User viewer, Map<Long, String> pictures) {
        Merchant m = o.getMerchant();
        User c = o.getClient();
        String clientName = fullName(c);
        double fee = o.getDeliveryFee() == null ? 0 : o.getDeliveryFee();
        // The client pays the store, so the store needs the reference and the screenshot to check its GCash.
        return MerchantOrderDTO.builder()
                .id(o.getId()).merchantId(m.getId()).merchantName(m.getName())
                .merchantImage(m.getBannerImage()).photo(photo(o, pictures)).clientAvatarUrl(c.getProfileImage())
                .merchantLat(m.getLat()).merchantLng(m.getLng())
                .merchantPrepTimeMin(m.getPrepTimeMin()).merchantPrepTimeMax(m.getPrepTimeMax())
                .clientId(c.getId()).clientName(clientName)
                .clientPhone(carries(o, viewer) ? c.getPhone() : null)
                .items(o.getItems() == null ? List.of() : new ArrayList<>(o.getItems()))
                .itemSubtotal(o.getItemSubtotal()).feePercent(o.getFeePercent()).feeGigCoins(o.getFeeGigCoins())
                .serviceFee(o.getServiceFee() == null ? 0.0 : o.getServiceFee())
                .paymentMethod(o.getPaymentMethod()).distanceKm(o.getDistanceKm())
                .distanceEstimated(o.getDistanceEstimated()).deliveryFee(o.getDeliveryFee())
                .totalPayable((o.getItemSubtotal() == null ? 0 : o.getItemSubtotal())
                        + (o.getServiceFee() == null ? 0 : o.getServiceFee()) + fee)
                .rider(riderView(o, viewer))
                .dropoffLat(o.getDropoffLat()).dropoffLng(o.getDropoffLng())
                .dropoffLabel(o.getDropoffLabel()).barangay(o.getBarangay()).city(o.getCity()).landmark(o.getLandmark())
                .referenceNumber(o.getReferenceNumber()).proofUrl(o.getProofUrl())
                .firstReferenceNumber(viewer != null && viewer.getRole() == Role.ADMIN ? o.getFirstReferenceNumber() : null)
                .firstProofUrl(viewer != null && viewer.getRole() == Role.ADMIN ? o.getFirstProofUrl() : null)
                .status(o.getStatus()).declineReason(o.getDeclineReason())
                .merchantDeadline(o.getMerchantDeadline()).searchStartedAt(o.getSearchStartedAt())
                .riderAcceptedAt(o.getRiderAcceptedAt()).paymentDeadline(o.getPaymentDeadline())
                .paymentSubmittedAt(o.getPaymentSubmittedAt()).paymentConfirmedAt(o.getPaymentConfirmedAt())
                .statusChangedAt(o.getStatusChangedAt()).deliveredAt(o.getDeliveredAt())
                .flaggedAt(o.getFlaggedAt()).flagReason(o.getFlagReason())
                .notTherePhotoUrl(viewer != null && viewer.getRole() == Role.ADMIN ? o.getNotTherePhotoUrl() : null)
                .pickupPhotoUrl(o.getPickupPhotoUrl())
                .notReceivedCount(o.getNotReceivedCount())
                .merchantGcashAccountName(paysStore(o, viewer) ? m.getOwner().getGcashAccountName() : null)
                .merchantGcashNumber(paysStore(o, viewer) ? m.getOwner().getGcashNumber() : null)
                .merchantGcashQrUrl(paysStore(o, viewer) ? m.getOwner().getGcashQrUrl() : null)
                .riderDeliveredAt(o.getRiderDeliveredAt())
                .riderFeePaidAt(o.getRiderFeePaidAt()).riderFeeReportedAt(o.getRiderFeeReportedAt())
                .canReportRider(o.getPaymentSubmittedAt() != null || o.getPaymentMethod() == RiderPaymentMethod.COD)
                .riderRated(o.getStatus() == MerchantOrderStatus.DELIVERED && viewer != null && c.getId().equals(viewer.getId())
                        && reviewRepo.existsByReviewerIdAndWorkTypeAndWorkId(viewer.getId(), Review.WorkType.MERCHANT_DELIVERY, o.getId()))
                .storeRated(o.getStatus() == MerchantOrderStatus.DELIVERED && viewer != null && c.getId().equals(viewer.getId())
                        && reviewRepo.existsByReviewerIdAndWorkTypeAndWorkId(viewer.getId(), Review.WorkType.MERCHANT_STORE, o.getId()))
                .riderLocation(riderLocation(o, viewer))
                .storeChatThreadId(storeChat(o, viewer))
                .riderStoreChatThreadId(riderStoreChat(o, viewer))
                .chatThreadId(o.getRider() == null ? null : ChatNotificationService.deliveryThreadId(o.getId()))
                .waitStartedAt(o.getWaitStartedAt()).waitEndsAt(DoorWait.endsAt(o))
                .waitSilent(o.getWaitStartedAt() != null && DoorWait.silent(o, ManilaTime.now()))
                .returnStartedAt(o.getReturnStartedAt()).returnedAt(o.getReturnedAt()).resumeStatus(o.getResumeStatus())
                .createdAt(o.getCreatedAt()).updatedAt(o.getUpdatedAt())
                .build();
    }

    private static Long storeChat(MerchantOrder o, User viewer) {
        boolean rider = viewer != null && o.getRider() != null && o.getRider().getUser().getId().equals(viewer.getId());
        if (viewer == null || viewer.getRole() == Role.ADMIN || rider) return null;
        return ChatClosure.closedAt(ChatClosure.endedAt(o), ManilaTime.now()) == null ? ChatNotificationService.storeThreadId(o.getId()) : null;
    }

    private static Long riderStoreChat(MerchantOrder o, User viewer) {
        if (viewer == null || o.getRider() == null) return null;
        boolean rider = o.getRider().getUser().getId().equals(viewer.getId());
        boolean store = owner(o).getId().equals(viewer.getId());
        if (rider == store) return null;
        return ChatClosure.closedAt(ChatClosure.endedAt(o), ManilaTime.now()) == null ? ChatNotificationService.pickupThreadId(o.getId()) : null;
    }

    private static boolean carries(MerchantOrder o, User viewer) {
        return viewer != null && o.getRider() != null && ACTIVE_WITH_RIDER.contains(o.getStatus())
                && o.getRider().getUser().getId().equals(viewer.getId());
    }

    private static RiderLocationDTO riderLocation(MerchantOrder o, User viewer) {
        PartnerRider r = o.getRider();
        if (r == null || viewer == null || r.getLastLat() == null || r.getLastLng() == null) return null;
        if (!ACTIVE_WITH_RIDER.contains(o.getStatus()) || o.getRiderDeliveredAt() != null) return null;
        boolean allowed = o.getClient().getId().equals(viewer.getId()) || owner(o).getId().equals(viewer.getId())
                || r.getUser().getId().equals(viewer.getId());
        return allowed ? new RiderLocationDTO(r.getLastLat(), r.getLastLng(), r.getLocationUpdatedAt()) : null;
    }

    private static MerchantOrderDTO.RiderView riderView(MerchantOrder o, User viewer) {
        PartnerRider r = o.getRider();
        if (r == null) return null;
        return new MerchantOrderDTO.RiderView(r.getId(), fullName(r.getUser()), r.getUser().getProfileImage(),
                r.getVehicleType(), r.getPlateNumber(), r.getUser().getIdVerifiedAt() != null,
                r.getUser().getRatingAverage(), r.getUser().getRatingCount());
    }

    /** The store's GCash goes to the order's own client, while the order waits for payment. */
    private static boolean paysStore(MerchantOrder o, User viewer) {
        return viewer != null && o.getStatus() == PENDING_PAYMENT && o.getClient().getId().equals(viewer.getId());
    }

    // ---- helpers ----

    static final String PAID_CANCELLED = "PAID_CANCELLED";
    static final String CLIENT_NOT_RECEIVED = "CLIENT_NOT_RECEIVED";
    static final String CLIENT_NOT_THERE = "CLIENT_NOT_THERE";
    static final String STORE_NOT_THERE = "STORE_NOT_THERE";
    static final String RIDER_NOT_THERE = "RIDER_NOT_THERE";
    /** Reports a person made and an admin must settle. The stale sweep must not overwrite them. */
    static final Set<String> DISPUTES = Set.of(CLIENT_NOT_RECEIVED, CLIENT_NOT_THERE, STORE_NOT_THERE, RIDER_NOT_THERE);

    static boolean disputed(MerchantOrder o) { return o.getFlagReason() != null && DISPUTES.contains(o.getFlagReason()); }

    private static String absent(String reason) {
        return switch (reason) { case CLIENT_NOT_THERE -> "client"; case STORE_NOT_THERE -> "store"; default -> "rider"; };
    }

    private static void clearFeeFlag(MerchantOrder o) {
        if (RiderOrderTimeoutService.RIDER_FEE_UNPAID.equals(o.getFlagReason())) o.setFlaggedAt(null);
    }

    private static void clearDispute(MerchantOrder o) {
        if (!disputed(o)) return;
        o.setFlaggedAt(null);
        o.setFlagReason(null);
    }

    private User requireAdmin() {
        User caller = currentUser.get();
        if (caller.getRole() != Role.ADMIN) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only admin can do this");
        return caller;
    }

    static final Set<MerchantOrderStatus> ACTIVE_WITH_RIDER = EnumSet.of(PENDING_PAYMENT, PREPARING, READY_FOR_PICKUP, PICKED_UP);

    private void requireRidersEnabled() {
        if (!Boolean.TRUE.equals(settings.getOrCreate().getRidersEnabled())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Partner Riders are not available right now");
        }
    }

    private void move(MerchantOrder o, MerchantOrderStatus to) {
        OrderTransitions.require(OrderTransitions.MERCHANT, o.getStatus(), to);
        o.setStatus(to);
        o.setStatusChangedAt(ManilaTime.now());
    }

    private static void requirePendingMerchant(MerchantOrder o) {
        if (o.getStatus() != PENDING_MERCHANT) throw conflict("This order isn't waiting for the store");
    }

    private void requirePaymentSubmitted(MerchantOrder o) {
        if (o.getStatus() != PENDING_PAYMENT || o.getPaymentSubmittedAt() == null) {
            throw conflict("No payment has been submitted for this order");
        }
    }

    private MerchantOrder lock(Long id) { return orderRepo.findByIdForUpdate(id).orElseThrow(this::notFound); }

    /** The store's side of an order: the owner, or staff. What staff did is recorded, and rolled back if the action is refused. */
    private MerchantOrder lockOwned(Long id, boolean payment, String action) {
        User caller = currentUser.requireNonAdmin();
        MerchantOrder o = lock(id);
        if (staff.actFor(caller, BusinessKind.MERCHANT, o.getMerchant().getId(), owner(o), payment,
                o.getClient(), o.getRider() == null ? null : o.getRider().getUser()) == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the store owner can do this");
        }
        logStaff(o, caller, action);
        return o;
    }

    private void logStaff(MerchantOrder o, User caller, String action) {
        staff.log(caller, BusinessKind.MERCHANT, o.getMerchant().getId(), owner(o), action + " order #" + o.getId());
    }

    private MerchantOrder lockRiderOrder(Long id, User user) {
        PartnerRider rider = riders.requireRider(user);
        MerchantOrder o = lock(id);
        if (o.getRider() == null || !o.getRider().getId().equals(rider.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This isn't your order");
        }
        return o;
    }

    void requireOrderable(Merchant merchant) {
        if (!Boolean.TRUE.equals(merchant.getIsVerified()) || !Boolean.TRUE.equals(merchant.getIsActive())
                || CurrentUser.suspended(merchant.getOwner())) {
            throw conflict("This merchant is not currently approved for orders");
        }
        if (!Boolean.TRUE.equals(merchant.getIsOpen())) throw conflict("This merchant is currently closed");
        if (!merchant.acceptsOrdersAt(ManilaTime.now().toLocalTime())) {
            throw conflict("This store is closed. It opens at " + openLabel(merchant));
        }
        if (!merchant.hasPaymentDetails() || CurrentUser.paused(merchant.getOwner())) throw conflict("This store can't take orders right now");
        if (merchant.getLat() == null || merchant.getLng() == null) {
            throw conflict("This store hasn't set its location yet");
        }
    }

    /** The client and the rider hear from the store, not from the one person there who tapped the button. */
    private static User clientOrRider(MerchantOrder o, User actor) {
        if (actor == null) return null;
        boolean client = actor.getId().equals(o.getClient().getId());
        boolean rider = o.getRider() != null && actor.getId().equals(o.getRider().getUser().getId());
        return client || rider ? actor : null;
    }

    private void notifyClient(MerchantOrder o, User actor, String title, String body, String key) {
        notifications.notify(o.getClient(), clientOrRider(o, actor), NotificationType.ORDER, title, body, "/orders/" + o.getId(), key);
    }

    private void notifyMerchant(MerchantOrder o, User actor, String title, String body, String key) {
        notifications.notify(owner(o), actor, NotificationType.ORDER, title, body, "/merchant-orders", key);
        staff.alertStaff(BusinessKind.MERCHANT, o.getMerchant().getId(), actor, NotificationType.ORDER, title, body, key);
    }

    private void notifyRider(MerchantOrder o, User actor, String title, String body, String key) {
        if (o.getRider() == null) return;
        notifications.notify(o.getRider().getUser(), clientOrRider(o, actor), NotificationType.ORDER, title, body, "/rider", key);
    }

    private static String peso(double amount) {
        return "₱" + String.format(amount == Math.rint(amount) ? "%,.0f" : "%,.2f", amount);
    }

    private static User owner(MerchantOrder o) { return o.getMerchant().getOwner(); }

    /** "8:00 AM" for the store's opening time. */
    private static String openLabel(Merchant m) {
        return m.openTimeOrDefault().format(DateTimeFormatter.ofPattern("h:mm a", Locale.US));
    }

    private static String merchantName(MerchantOrder o) {
        String n = o.getMerchant().getName();
        return n == null || n.isBlank() ? "the store" : n;
    }

    private static String fullName(User u) {
        return ((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim();
    }

    private static ResponseStatusException conflict(String msg) { return new ResponseStatusException(HttpStatus.CONFLICT, msg); }

    private ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"); }
}
