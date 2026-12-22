package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.GigCoinTransaction;
import com.wegotcha.backend.domain.TransactionType;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.WalletTransactionDTO;
import com.wegotcha.backend.repository.GigCoinTransactionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class WalletControllerTest {
    private final GigCoinTransactionRepository ledger = mock(GigCoinTransactionRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final WalletController controller = new WalletController(ledger, currentUser);

    @Test
    void listsOnlyTheCallersEntriesIncludingFees() {
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(15L).build());
        GigCoinTransaction fee = GigCoinTransaction.builder().id(3L).amount(-25).balanceAfter(465)
            .type(TransactionType.COMPLETION_DEDUCTION_GIGSTER_BOOKING).description("Gigster fee for gig #459").build();
        when(ledger.findByUserId(eq(15L), any())).thenReturn(new PageImpl<>(List.of(fee)));

        WalletTransactionDTO row = controller.transactions(0, 20).getContent().get(0);

        assertEquals(-25, row.amount());
        assertEquals(465, row.balanceAfter());
        assertEquals("Gigster fee for gig #459", row.description());
    }

    @Test
    void pageSizeIsCapped() {
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(15L).build());
        when(ledger.findByUserId(eq(15L), any())).thenReturn(new PageImpl<>(List.of()));

        controller.transactions(-1, 5000);

        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(ledger).findByUserId(eq(15L), page.capture());
        assertEquals(50, page.getValue().getPageSize());
        assertEquals(0, page.getValue().getPageNumber());
    }
}
