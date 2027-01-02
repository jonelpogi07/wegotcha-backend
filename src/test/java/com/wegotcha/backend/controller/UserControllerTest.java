package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.Merchant;
import com.wegotcha.backend.domain.MerchantCategory;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.SystemSettingsService;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class UserControllerTest {
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final UserRepository users = mock(UserRepository.class);
    private final GigsterServiceRepository services = mock(GigsterServiceRepository.class);
    private final com.wegotcha.backend.service.NotificationService notifications = mock(com.wegotcha.backend.service.NotificationService.class);
    private final com.wegotcha.backend.service.EmailSender emails = mock(com.wegotcha.backend.service.EmailSender.class);
    private final UserController controller =
        new UserController(org.mockito.Mockito.mock(com.wegotcha.backend.service.OpenFees.class), currentUser, users, mock(ReviewRepository.class), services, org.mockito.Mockito.mock(com.wegotcha.backend.service.AccountExportService.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.AccountDeletionService.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), notifications, emails, org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class));

    private UpdateLocationRequest pin(Double lat, Double lng) {
        UpdateLocationRequest r = new UpdateLocationRequest();
        r.setLat(lat);
        r.setLng(lng);
        return r;
    }

    @Test
    void updateMyLocationSavesPin() {
        User u = User.builder().id(1L).build();
        when(currentUser.get()).thenReturn(u);
        when(services.findByOwnerIdOrderBySortOrderAscIdAsc(1L)).thenReturn(List.of());

        UserDTO dto = controller.updateMyLocation(pin(15.48, 120.59));

        assertEquals(15.48, u.getHomeLat());
        assertEquals(120.59, u.getHomeLng());
        assertEquals(15.48, dto.getHomeLat());
        verify(users).save(u);
    }

    @Test
    void updateMyLocationRejectsHalfPin() {
        when(currentUser.get()).thenReturn(User.builder().id(1L).build());
        assertThrows(ResponseStatusException.class, () -> controller.updateMyLocation(pin(15.0, null)));
        assertThrows(ResponseStatusException.class, () -> controller.updateMyLocation(pin(null, null)));
        verify(users, never()).save(any());
    }

    private UpdateGcashRequest gcash(String name, String number, String qr) {
        UpdateGcashRequest r = new UpdateGcashRequest();
        r.setAccountName(name);
        r.setNumber(number);
        r.setQrUrl(qr);
        return r;
    }

    @Test
    void changingTheGcashNumberTellsTheOwner() {
        User u = User.builder().id(1L).email("ana@example.com").build();
        when(currentUser.requireNonAdmin()).thenReturn(u);
        String cloud = com.wegotcha.backend.common.UploadUrl.configuredCloudName();
        String qr = "https://res.cloudinary.com/" + (cloud.isBlank() ? "c" : cloud) + "/qr.jpg";
        controller.updateGcash(gcash("Ana", "09171234567", qr));
        controller.updateGcash(gcash("Ana C", "09171234567", qr));
        verifyNoInteractions(emails, notifications); // the first number, then the same number
        controller.updateGcash(gcash("Ana", "09171234567", qr.replace("qr.jpg", "other.jpg"))); // payers scan the picture
        verify(emails).sendNotice(any(), any(), org.mockito.ArgumentMatchers.contains("4567"));
        controller.updateGcash(gcash("Ana", "09179999999", qr));
        verify(emails).sendNotice(org.mockito.ArgumentMatchers.eq("ana@example.com"), any(), org.mockito.ArgumentMatchers.contains("9999"));
        verify(notifications).notify(org.mockito.ArgumentMatchers.eq(u), org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.eq(com.wegotcha.backend.domain.NotificationType.ACCOUNT),
            any(), org.mockito.ArgumentMatchers.contains("9999"), any(), org.mockito.ArgumentMatchers.isNull());
    }

    @Test
    void tooLongProfileTextIsRefused() {
        when(currentUser.get()).thenReturn(User.builder().id(1L).build());
        UpdateUserRequest name = new UpdateUserRequest();
        name.setFirstName("a".repeat(101));
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> controller.update(name)).getStatusCode().value());
        UpdateUserRequest bio = new UpdateUserRequest();
        bio.setBio("a".repeat(2001));
        assertEquals(400, assertThrows(ResponseStatusException.class, () -> controller.update(bio)).getStatusCode().value());
    }

    @Test
    void savesOneGcashAccountAndShowsItOnlyToItsOwner() {
        User u = User.builder().id(1L).build();
        when(currentUser.requireNonAdmin()).thenReturn(u);
        when(services.findByOwnerIdOrderBySortOrderAscIdAsc(1L)).thenReturn(List.of());
        String cloud = com.wegotcha.backend.common.UploadUrl.configuredCloudName();
        String qr = "https://res.cloudinary.com/" + (cloud.isBlank() ? "c" : cloud) + "/qr.jpg";

        UserDTO dto = controller.updateGcash(gcash(" Ana Cruz ", "+63 917-123-4567", qr));

        assertEquals("Ana Cruz", u.getGcashAccountName());
        assertEquals("09171234567", u.getGcashNumber());
        assertTrue(u.hasGcash());
        assertEquals("09171234567", dto.getGcashNumber());
        assertNull(com.wegotcha.backend.mapper.UserMapper.toDto(u).getGcashNumber());
        verify(users).save(u);
        for (GcashCase bad : List.of(new GcashCase(" ", "09171234567", qr), new GcashCase("Ana", "12345", qr),
                new GcashCase("Ana", "09171234567", null), new GcashCase("Ana", "09171234567", "https://evil.test/qr.jpg"))) {
            assertThrows(ResponseStatusException.class, () -> controller.updateGcash(gcash(bad.name, bad.number, bad.qr)));
        }
        verify(users, times(1)).save(any());
    }

    private record GcashCase(String name, String number, String qr) {}

    @Test
    void publicUserSummaryHasNoHomePin() {
        for (Class<?> c : List.of(UserSummaryDTO.class, ApplicantDTO.class, NearbyGigsterDTO.class)) {
            for (var f : c.getDeclaredFields()) {
                assertFalse(f.getName().startsWith("homeL") || f.getName().startsWith("gcash"), c.getSimpleName() + "." + f.getName());
            }
        }
    }

    @Test
    void merchantCreatePersistsPin() {
        MerchantRepository repo = mock(MerchantRepository.class);
        CurrentUser cu = mock(CurrentUser.class);
        User owner = User.builder().id(2L).idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).build();
        when(cu.requireNonAdmin()).thenReturn(owner);
        when(repo.findByOwnerId(2L)).thenReturn(Optional.empty());
        MerchantController mc = new MerchantController(repo, mock(MerchantProductRepository.class), cu,
            mock(SystemSettingsService.class), mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.PartnerRiderService.class), org.mockito.Mockito.mock(com.wegotcha.backend.repository.MerchantOrderRepository.class), org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class));
        CreateMerchantRequest req = new CreateMerchantRequest();
        req.setName("Shop");
        req.setCategories(List.of(MerchantCategory.FOOD));
        req.setBarangay("B");
        req.setCity("C");
        req.setLat(15.5);
        req.setLng(120.6);

        MerchantDTO dto = mc.create(req);

        assertEquals(15.5, dto.getLat());
        assertEquals(120.6, dto.getLng());
        req.setLng(null);
        assertThrows(ResponseStatusException.class, () -> mc.create(req));
    }

    @Test
    void merchantUpdatePersistsPin() {
        MerchantRepository repo = mock(MerchantRepository.class);
        CurrentUser cu = mock(CurrentUser.class);
        User owner = User.builder().id(2L).build();
        when(cu.requireNonAdmin()).thenReturn(owner);
        when(cu.get()).thenReturn(owner);
        Merchant m = Merchant.builder().id(9L).owner(owner).name("S").barangay("B").city("C").build();
        when(repo.findById(9L)).thenReturn(Optional.of(m));
        when(repo.save(m)).thenReturn(m);
        MerchantController mc = new MerchantController(repo, mock(MerchantProductRepository.class), cu,
            mock(SystemSettingsService.class), mock(com.wegotcha.backend.service.BlockService.class), com.wegotcha.backend.support.TestStaff.none(), mock(com.wegotcha.backend.service.PartnerRiderService.class), org.mockito.Mockito.mock(com.wegotcha.backend.repository.MerchantOrderRepository.class), org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class));
        UpdateMerchantRequest req = new UpdateMerchantRequest();
        req.setName("S");
        req.setCategories(List.of(MerchantCategory.FOOD));
        req.setBarangay("B");
        req.setCity("C");
        req.setIsOpen(true);
        req.setPrepTimeMin(5);
        req.setPrepTimeMax(10);
        req.setLat(15.5);
        req.setLng(120.6);

        mc.update(9L, req);

        assertEquals(15.5, m.getLat());
        assertEquals(120.6, m.getLng());
    }

    @Test
    void contactsAreSavedKeptAndRemoved() {
        User u = User.builder().id(1L).build();
        when(currentUser.get()).thenReturn(u);
        UpdateUserRequest req = new UpdateUserRequest();
        req.setViberNumber("+63 917 123 4567");
        req.setWhatsappNumber("09181234567");
        req.setMessengerUsername("https://m.me/juan.dc");
        req.setTelegram("@juan_dc");
        UserDTO dto = controller.update(req);
        assertEquals("09171234567", dto.getViberNumber());
        assertEquals("09181234567", dto.getWhatsappNumber());
        assertEquals("juan.dc", dto.getMessengerUsername());
        assertEquals("juan_dc", dto.getTelegram());

        UpdateUserRequest older = new UpdateUserRequest();
        older.setBio("hi");
        controller.update(older);
        assertEquals("09181234567", u.getWhatsappNumber());

        UpdateUserRequest clear = new UpdateUserRequest();
        clear.setWhatsappNumber("");
        controller.update(clear);
        assertNull(u.getWhatsappNumber());
        assertEquals("09171234567", u.getViberNumber());
    }

    @Test
    void aVerifiedNameCanOnlyBeRespelled() {
        User u = User.builder().id(1L).firstName("Jose").lastName("Peña").idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).build();
        when(currentUser.get()).thenReturn(u);
        UpdateUserRequest req = new UpdateUserRequest();
        req.setFirstName("Pedro");
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> controller.update(req)).getStatusCode().value());
        req.setFirstName("José");
        req.setLastName("Pena");
        controller.update(req);
        assertEquals("José", u.getFirstName());
    }

    @Test
    void offeringAGigsterServiceNeedsAVerifiedId() {
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(1L).build());
        assertEquals(403, assertThrows(ResponseStatusException.class,
            () -> controller.addGigsterService(new GigsterServiceRequest())).getStatusCode().value());
    }

    @Test
    void gigsterServiceWithErrandsSkillRejected() {
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(1L).idVerifiedAt(com.wegotcha.backend.common.ManilaTime.now()).build());
        GigsterServiceRequest req = new GigsterServiceRequest();
        req.setName("Runner"); req.setSkill(com.wegotcha.backend.domain.JobCategory.ERRANDS_DELIVERY); req.setRate(10.0);
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.addGigsterService(req));
        assertEquals(400, e.getStatusCode().value());
        assertEquals(JobController.ERRANDS_MSG, e.getReason());
        assertEquals(400, assertThrows(ResponseStatusException.class,
            () -> controller.updateGigsterService(1L, req)).getStatusCode().value());
    }
}
