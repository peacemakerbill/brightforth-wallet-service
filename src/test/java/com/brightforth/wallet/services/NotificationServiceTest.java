package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.models.Notification;
import com.brightforth.wallet.repositories.NotificationRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

class NotificationServiceTest {

    private NotificationRepository repository;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        repository = mock(NotificationRepository.class);
        service = new NotificationService(repository);
    }

    @Test
    void aNotificationIsStampedAndSavedForThePerson() {
        service.add("u1", "MONEY_IN", "Money received", "USD 5.00 from a@b.c");
        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(repository).save(saved.capture());
        assertEquals("u1", saved.getValue().getUserId());
        assertNotNull(saved.getValue().getCreatedAt());
        assertEquals(null, saved.getValue().getReadAt());
    }

    @Test
    void aFailureToSaveNeverReachesThePayment() {
        doThrow(new IllegalStateException("database down")).when(repository).save(any(Notification.class));
        service.add("u1", "MONEY_IN", "t", "x");
        service.add(null, "MONEY_IN", "t", "x");
        service.add(" ", "MONEY_IN", "t", "x");
    }

    @Test
    void theListCarriesTheUnreadCount() {
        Notification read = new Notification();
        read.setId("n1");
        read.setReadAt(java.time.LocalDateTime.now());
        Notification fresh = new Notification();
        fresh.setId("n2");
        when(repository.findTop50ByUserIdOrderByCreatedAtDesc("u1")).thenReturn(List.of(fresh, read));
        when(repository.countByUserIdAndReadAtIsNull("u1")).thenReturn(1L);
        NotificationService.Page page = service.list("u1");
        assertEquals(1, page.unread());
        assertEquals(false, page.items().get(0).read());
        assertTrue(page.items().get(1).read());
    }

    @Test
    void onlyTheOwnerCanMarkOneAsRead() {
        when(repository.findByIdAndUserId("n1", "other")).thenReturn(Optional.empty());
        assertThrows(ResponseStatusException.class, () -> service.markRead("other", "n1"));
        verify(repository, never()).save(any(Notification.class));
    }

    @Test
    void markingAllAsReadStampsEachUnreadOne() {
        Notification a = new Notification();
        Notification b = new Notification();
        when(repository.findByUserIdAndReadAtIsNull("u1")).thenReturn(List.of(a, b));
        assertEquals(2, service.markAllRead("u1"));
        assertNotNull(a.getReadAt());
        assertNotNull(b.getReadAt());
    }
}
