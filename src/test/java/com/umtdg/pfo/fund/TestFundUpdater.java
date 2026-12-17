package com.umtdg.pfo.fund;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.umtdg.pfo.DateRange;
import com.umtdg.pfo.exception.UpdateFundsException;

class TestFundUpdater {
    private FundService service;
    private List<Runnable> tasks;
    private FundUpdater updater;

    private final DateRange request = new DateRange();
    private final DateRange resolved = new DateRange(
        LocalDate.of(2026, 7, 2), LocalDate.of(2026, 12, 17)
    );

    @BeforeEach
    void setUp() throws UpdateFundsException {
        service = mock(FundService.class);
        when(service.resolveUpdateRange(request)).thenReturn(resolved);

        // Queue tasks instead of running them so tests control when they finish
        tasks = new ArrayList<>();
        updater = new FundUpdater(service, tasks::add);
    }

    @Test
    void givenRange_shouldReturnResolvedRangeAndUpdateInBackground()
        throws UpdateFundsException {
        assertSame(resolved, updater.start(request));
        verify(service, never()).updateFunds(resolved);

        assertEquals(1, tasks.size());
        tasks.get(0).run();
        verify(service).updateFunds(resolved);
    }

    @Test
    void givenRunningUpdate_shouldRejectUntilItFinishes() throws UpdateFundsException {
        updater.start(request);

        UpdateFundsException exception = assertThrows(
            UpdateFundsException.class, () -> updater.start(request)
        );
        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertEquals(1, tasks.size());

        tasks.get(0).run();
        updater.start(request);
        assertEquals(2, tasks.size());
    }

    @Test
    void givenFailingUpdate_shouldAllowNextUpdate() throws UpdateFundsException {
        doThrow(new IllegalStateException("TEFAS is down"))
            .when(service)
            .updateFunds(resolved);

        updater.start(request);
        tasks.get(0).run();

        updater.start(request);
        tasks.get(1).run();
        verify(service, times(2)).updateFunds(resolved);
    }

    @Test
    void givenInvalidRange_shouldThrowWithoutStartingUpdate()
        throws UpdateFundsException {
        DateRange invalid = new DateRange(
            LocalDate.of(2026, 12, 17), LocalDate.of(2026, 7, 2)
        );
        when(service.resolveUpdateRange(invalid))
            .thenThrow(new UpdateFundsException("Start date cannot be after end date"));

        assertThrows(UpdateFundsException.class, () -> updater.start(invalid));
        assertTrue(tasks.isEmpty());

        updater.start(request);
        assertEquals(1, tasks.size());
    }

    @Test
    void givenRejectedTask_shouldAllowNextUpdate() throws UpdateFundsException {
        FundUpdater rejecting = new FundUpdater(service, task -> {
            throw new IllegalStateException("Executor is shut down");
        });

        assertThrows(IllegalStateException.class, () -> rejecting.start(request));
        assertThrows(IllegalStateException.class, () -> rejecting.start(request));
    }
}
