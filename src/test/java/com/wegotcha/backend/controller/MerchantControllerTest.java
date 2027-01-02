package com.wegotcha.backend.controller;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.domain.Merchant;
import com.wegotcha.backend.domain.MerchantCategory;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.CreateMerchantRequest;
import com.wegotcha.backend.dto.UpdateMerchantRequest;
import com.wegotcha.backend.repository.MerchantProductRepository;
import com.wegotcha.backend.repository.MerchantRepository;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.service.SystemSettingsService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MerchantControllerTest {
    private static final String MSG = "Prep time minimum can't be more than the maximum";

    private final MerchantRepository repo = mock(MerchantRepository.class);
    private final com.wegotcha.backend.service.PartnerRiderService riders = mock(com.wegotcha.backend.service.PartnerRiderService.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final MerchantController controller = new MerchantController(
        repo, mock(MerchantProductRepository.class), currentUser, mock(SystemSettingsService.class), mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), riders, org.mockito.Mockito.mock(com.wegotcha.backend.repository.MerchantOrderRepository.class), org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class));
    private final User owner = User.builder().id(5L).idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).build();

    MerchantControllerTest() {
        com.wegotcha.backend.common.UploadUrl.configure("cloudinary://k:s@demo");
        when(currentUser.requireNonAdmin()).thenReturn(owner);
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private static CreateMerchantRequest createRequest(Integer min, Integer max) {
        CreateMerchantRequest r = new CreateMerchantRequest();
        r.setName("Shop");
        r.setCategories(List.of(MerchantCategory.FOOD));
        r.setBarangay("Bamban");
        r.setCity("Tarlac");
        r.setPrepTimeMin(min);
        r.setPrepTimeMax(max);
        return r;
    }

    private static UpdateMerchantRequest updateRequest(Integer min, Integer max) {
        UpdateMerchantRequest r = new UpdateMerchantRequest();
        r.setName("Shop");
        r.setCategories(List.of(MerchantCategory.FOOD));
        r.setBarangay("Bamban");
        r.setCity("Tarlac");
        r.setIsOpen(true);
        r.setPrepTimeMin(min);
        r.setPrepTimeMax(max);
        return r;
    }

    private Merchant stored(User ownedBy, Integer min, Integer max) {
        Merchant m = Merchant.builder().id(1L).owner(ownedBy).prepTimeMin(min).prepTimeMax(max).build();
        when(repo.findById(1L)).thenReturn(Optional.of(m));
        return m;
    }

    private static void assertStatus(int status, String reason, org.junit.jupiter.api.function.Executable call) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, call);
        assertEquals(status, e.getStatusCode().value());
        if (reason != null) assertEquals(reason, e.getReason());
    }

    @Test
    void openingAStoreNeedsAVerifiedId() {
        owner.setIdVerifiedAt(null);
        assertStatus(403, null, () -> controller.create(new CreateMerchantRequest()));
    }

    @Test
    void createPrepTimeMinAboveMaxIsRefused() {
        assertStatus(400, MSG, () -> controller.create(createRequest(60, 10)));
        verify(repo, never()).save(any());
    }

    @Test
    void updatePrepTimeMinAboveMaxIsRefused() {
        stored(owner, 15, 20);
        assertStatus(400, MSG, () -> controller.update(1L, updateRequest(60, 10)));
    }

    @Test
    void updateWithOnlyMinAboveStoredMaxIsRefused() {
        stored(owner, 15, 20);
        assertStatus(400, MSG, () -> controller.update(1L, updateRequest(40, null)));
    }

    @Test
    void updateWithOnlyMaxBelowStoredMinIsRefused() {
        Merchant m = stored(owner, 30, 45);
        assertStatus(400, MSG, () -> controller.update(1L, updateRequest(null, 10)));
        assertEquals(30, m.getPrepTimeMin());
        assertEquals(45, m.getPrepTimeMax());
    }

    @Test
    void equalPrepTimesAreAllowed() {
        assertDoesNotThrow(() -> controller.create(createRequest(20, 20)));
        stored(owner, 15, 20);
        assertDoesNotThrow(() -> controller.update(1L, updateRequest(25, 25)));
    }

    @Test
    void nonOwnerWithBadPrepRangeGetsForbiddenFirst() {
        stored(User.builder().id(99L).build(), 15, 20);
        assertStatus(403, null, () -> controller.update(1L, updateRequest(60, 10)));
    }

    @Test
    void createRefusesNonUploadBanner() {
        CreateMerchantRequest r = createRequest(null, null);
        r.setBannerImage("javascript:alert(1)");
        assertStatus(400, null, () -> controller.create(r));
        verify(repo, never()).save(any());
    }

    @Test
    void createIgnoresPostedGigPostCost() throws Exception {
        CreateMerchantRequest r = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .readValue("{\"name\":\"Shop\",\"categories\":[\"FOOD\"],\"barangay\":\"Bamban\",\"city\":\"Tarlac\",\"gigPostCost\":0}",
                CreateMerchantRequest.class);
        controller.create(r);
        ArgumentCaptor<Merchant> saved = ArgumentCaptor.forClass(Merchant.class);
        verify(repo).save(saved.capture());
        assertNull(saved.getValue().getGigPostCost());
    }

    @Test
    void theStorePageSaysWhenNoRiderIsNear() {
        Merchant m = Merchant.builder().id(1L).owner(owner).name("Shop").lat(15.2).lng(120.5).isVerified(true).isActive(true).build();
        when(repo.findWithProductsById(1L)).thenReturn(Optional.of(m));
        assertEquals(false, controller.get(1L).getRidersNearby());
        when(riders.hasCoverage(15.2, 120.5)).thenReturn(true);
        assertEquals(true, controller.get(1L).getRidersNearby());
    }
}
