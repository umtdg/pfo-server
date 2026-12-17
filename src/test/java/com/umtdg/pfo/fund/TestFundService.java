package com.umtdg.pfo.fund;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.umtdg.pfo.DateRange;
import com.umtdg.pfo.DateUtils;
import com.umtdg.pfo.exception.UpdateFundsException;
import com.umtdg.pfo.fund.info.FundInfoRepository;
import com.umtdg.pfo.fund.price.FundPriceRepository;
import com.umtdg.pfo.fund.price.FundPriceStatsRepository;
import com.umtdg.pfo.tefas.TefasClient;

class TestFundService {
    private FundPriceRepository priceRepository;
    private FundService service;

    @BeforeEach
    void setUp() {
        priceRepository = mock(FundPriceRepository.class);
        service = new FundService(
            mock(FundBatchRepository.class),
            mock(FundInfoRepository.class),
            priceRepository,
            mock(FundPriceStatsRepository.class),
            mock(TefasClient.class)
        );
    }

    @Test
    void givenEmptyRange_shouldResolveFromLatestStoredDateToPrevBDay()
        throws UpdateFundsException {
        LocalDate topDate = LocalDate.of(2026, 7, 2);
        when(priceRepository.findTopDate()).thenReturn(topDate);

        DateRange resolved = service.resolveUpdateRange(new DateRange());

        assertEquals(new DateRange(topDate, DateUtils.prevBDay()), resolved);
    }

    @Test
    void givenEmptyRangeAndNoStoredPrices_shouldResolveToPrevBDay()
        throws UpdateFundsException {
        LocalDate prevBDay = DateUtils.prevBDay();

        DateRange resolved = service.resolveUpdateRange(new DateRange());

        assertEquals(new DateRange(prevBDay, prevBDay), resolved);
    }

    @Test
    void givenFullRange_shouldKeepIt() throws UpdateFundsException {
        DateRange range = new DateRange(
            LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5)
        );

        assertEquals(range, service.resolveUpdateRange(range));
    }

    @Test
    void givenStartAfterEnd_shouldThrow() {
        DateRange range = new DateRange(
            LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 1)
        );

        UpdateFundsException exception = assertThrows(
            UpdateFundsException.class, () -> service.resolveUpdateRange(range)
        );
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }
}
