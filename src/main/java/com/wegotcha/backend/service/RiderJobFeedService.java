package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.RiderHistoryItemDTO;
import com.wegotcha.backend.dto.RiderJobDTO;
import com.wegotcha.backend.dto.RiderSummaryDTO;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import com.wegotcha.backend.repository.MerchantProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What a rider can take right now (merchant deliveries) and what they're already carrying. */
@Service
@RequiredArgsConstructor
public class RiderJobFeedService {
    private final MerchantOrderRepository merchantRepo;
    private final PartnerRiderService riders;
    private final CurrentUser currentUser;
    private final BusinessStaffService staff;
    private final SystemSettingsService settings;
    private final MerchantProductRepository productRepo;
    private final RoadDistanceService roads;
    private final BlockService blocks;
    private final RiderDropRules drops;

    /**
     * Open deliveries to pick up within the delivery limit of the rider, nearest first when the pin is sent (then stored as
     * their last location), else oldest first. A rider whose place was never known sees them all.
     */
    @Transactional
    public List<RiderJobDTO> available(Double lat, Double lng) {
        User user = currentUser.requireNonAdmin();
        PartnerRider rider = riders.requireActiveRider(user);
        if (!Boolean.TRUE.equals(rider.getIsAvailable())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Turn on availability to see jobs");
        }
        drops.requireNotResting(user.getId());
        boolean located = lat != null && lng != null;
        if (located) {
            GeoUtil.requireValidPin(lat, lng, true);
            riders.updateLocation(lat, lng);
        }

        Double fromLat = located ? lat : rider.getLastLat(), fromLng = located ? lng : rider.getLastLng();
        double maxKm = settings.getOrCreate().riderPickupKm();
        Set<Long> worksAt = staff.workplaces(user, com.wegotcha.backend.domain.BusinessKind.MERCHANT);
        Set<Long> blocked = blocks.blockedEitherWay(user.getId());
        Set<Long> handedBack = drops.handedBack(user.getId());
        List<MerchantOrder> open = new ArrayList<>();
        List<MerchantOrder> searching = merchantRepo.findSearching();
        Map<Long, String> pictures = productRepo.pictures(searching);
        for (MerchantOrder o : searching) {
            Merchant m = o.getMerchant();
            if (handedBack.contains(o.getId())) continue;
            if (m.getLat() == null || m.getLng() == null) continue;
            if (!GeoUtil.maybeWithin(maxKm, fromLat, fromLng, m.getLat(), m.getLng())) continue;
            if (isOwn(user, o.getClient()) || isOwn(user, m.getOwner()) || worksAt.contains(m.getId())) continue;
            if (blocked.contains(o.getClient().getId()) || blocked.contains(m.getOwner().getId())) continue;
            open.add(o);
        }
        List<RiderJobDTO> out = jobs(open, located ? lat : null, lng, pictures);
        out.sort(Comparator.comparingDouble(RiderJobDTO::distanceToPickupKm)); // stable: ties keep oldest-first
        return out;
    }

    /** The rider's own non-terminal orders, newest change first. */
    @Transactional(readOnly = true)
    public List<RiderJobDTO> active() {
        PartnerRider rider = riders.requireRider(currentUser.requireNonAdmin());
        List<MerchantOrder> mine = merchantRepo.findForRider(rider.getId(), MerchantOrderService.ACTIVE_WITH_RIDER);
        return jobs(mine, rider.getLastLat(), rider.getLastLng(), productRepo.pictures(mine));
    }

    private static final Set<MerchantOrderStatus> HISTORY_STATUSES = EnumSet.of(MerchantOrderStatus.DELIVERED,
            MerchantOrderStatus.CANCELLED, MerchantOrderStatus.EXPIRED, MerchantOrderStatus.REJECTED_BY_MERCHANT);
    private static final LocalDateTime FAR_PAST = LocalDateTime.of(1970, 1, 1, 0, 0), FAR_FUTURE = LocalDateTime.of(2999, 1, 1, 0, 0);

    /** The rider's finished orders (Manila days from..to inclusive, omitted = unbounded), a page at a time. */
    @Transactional(readOnly = true)
    public Page<RiderHistoryItemDTO> history(LocalDate from, LocalDate to, MerchantOrderStatus status, String payment,
                                             String q, String sort, int page, int size) {
        PartnerRider rider = riders.requireRider(currentUser.requireNonAdmin());
        if (status != null && !HISTORY_STATUSES.contains(status)) throw bad("Unsupported status");
        Sort order;
        if (sort == null || sort.equals("newest")) order = Sort.by(Sort.Order.desc("statusChangedAt"), Sort.Order.desc("id"));
        else if (sort.equals("fee")) order = Sort.by(Sort.Order.desc("deliveryFee"), Sort.Order.desc("statusChangedAt"));
        else throw bad("sort must be newest or fee");
        RiderPaymentMethod pay = paymentOf(payment);
        String like = "%" + (q == null ? "" : q.trim().toLowerCase()) + "%";
        return merchantRepo.findRiderHistory(rider.getId(), status == null ? HISTORY_STATUSES : Set.of(status), pay == null,
                pay == null ? RiderPaymentMethod.COD : pay, start(from, to), end(to), like,
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50), order)).map(RiderJobFeedService::historyItem);
    }

    /** Totals for the same window and payment filter; never affected by paging, search or status. */
    @Transactional(readOnly = true)
    public RiderSummaryDTO summary(LocalDate from, LocalDate to, String payment) {
        PartnerRider rider = riders.requireRider(currentUser.requireNonAdmin());
        RiderPaymentMethod pay = paymentOf(payment);
        var t = merchantRepo.riderTotals(rider.getId(), HISTORY_STATUSES, pay == null,
                pay == null ? RiderPaymentMethod.COD : pay, start(from, to), end(to));
        return new RiderSummaryDTO(t.getEarnings().doubleValue(), t.getDelivered().longValue(), t.getKm().doubleValue(), t.getCancelled().longValue());
    }

    private static LocalDateTime start(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) throw bad("from must not be after to");
        return from == null ? FAR_PAST : from.atStartOfDay();
    }

    private static LocalDateTime end(LocalDate to) { return to == null ? FAR_FUTURE : to.plusDays(1).atStartOfDay(); }

    private static RiderPaymentMethod paymentOf(String p) {
        if (p == null || p.isBlank()) return null;
        return switch (p.toUpperCase()) {
            case "COD" -> RiderPaymentMethod.COD;
            case "ONLINE", "ONLINE_PAYMENT" -> RiderPaymentMethod.ONLINE_PAYMENT;
            default -> throw bad("payment must be COD or ONLINE");
        };
    }

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }

    private static RiderHistoryItemDTO historyItem(MerchantOrder o) {
        String store = o.getMerchant().getName();
        return new RiderHistoryItemDTO(o.getId(), store, store, o.getDropoffLabel(),
                o.getDeliveredAt() != null ? o.getDeliveredAt() : o.getStatusChangedAt(), o.getDeliveryFee(),
                o.getDistanceKm(), o.getPaymentMethod(), o.getStatus());
    }

    private static boolean isOwn(User rider, User other) { return other != null && other.getId().equals(rider.getId()); }

    /** The orders with the road km from the rider to each store. 0 km means "unknown" (no pin) or already picked up; the app hides it then. */
    private List<RiderJobDTO> jobs(List<MerchantOrder> orders, Double lat, Double lng, Map<Long, String> pictures) {
        List<double[]> stores = lat == null || lng == null ? List.of() : orders.stream().filter(RiderJobFeedService::goesToStore)
                .map(o -> new double[]{o.getMerchant().getLat(), o.getMerchant().getLng()}).toList();
        Iterator<Double> km = stores.isEmpty() ? Collections.emptyIterator() : roads.kmToEach(lat, lng, stores).iterator();
        List<RiderJobDTO> out = new ArrayList<>();
        for (MerchantOrder o : orders) out.add(merchantJob(o, goesToStore(o) && km.hasNext() ? km.next() : 0, pictures));
        return out;
    }

    private static boolean goesToStore(MerchantOrder o) {
        return o.getStatus() != MerchantOrderStatus.PICKED_UP && o.getMerchant().getLat() != null && o.getMerchant().getLng() != null;
    }

    private static RiderJobDTO merchantJob(MerchantOrder o, double distanceToPickupKm, Map<Long, String> pictures) {
        Merchant m = o.getMerchant();
        int fee = o.getDeliveryFee() == null ? 0 : o.getDeliveryFee();
        double items = o.getItemSubtotal() == null ? 0 : o.getItemSubtotal();
        double serviceFee = o.getServiceFee() == null ? 0 : o.getServiceFee();
        return new RiderJobDTO("DELIVERY", o.getId(), m.getName(), m.getLat() == null ? 0 : m.getLat(),
                m.getLng() == null ? 0 : m.getLng(), o.getDropoffLabel(), o.getBarangay(), o.getCity(), distanceToPickupKm,
                o.getDistanceKm() == null ? 0 : o.getDistanceKm(), fee, items + fee + serviceFee, items, serviceFee, o.getFeePercent(),
                o.getPaymentMethod(), o.getSearchStartedAt(), o.getRiderDeliveredAt(), List.copyOf(o.getItems()),
                m.getBannerImage(), MerchantOrderService.photo(o, pictures));
    }
}
