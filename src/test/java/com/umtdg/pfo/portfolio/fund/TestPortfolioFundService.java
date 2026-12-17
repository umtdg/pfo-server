package com.umtdg.pfo.portfolio.fund;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Sort;

import com.umtdg.pfo.fund.FundService;
import com.umtdg.pfo.portfolio.Portfolio;
import com.umtdg.pfo.portfolio.fund.dto.PortfolioFundPred;
import com.umtdg.pfo.portfolio.fund.dto.PortfolioFundUpdate;
import com.umtdg.pfo.portfolio.price.PortfolioFundPrice;
import com.umtdg.pfo.portfolio.price.PortfolioFundPriceRepository;

class TestPortfolioFundService {
    private static final double DELTA = 1e-9;

    private PortfolioFundRepository fundRepository;
    private PortfolioFundPriceRepository fundPriceRepository;
    private PortfolioFundService service;
    private Portfolio portfolio;

    @BeforeEach
    void setUp() {
        fundRepository = mock(PortfolioFundRepository.class);
        fundPriceRepository = mock(PortfolioFundPriceRepository.class);
        service = new PortfolioFundService(
            mock(FundService.class),
            fundRepository,
            fundPriceRepository
        );

        portfolio = new Portfolio("Portfolio");
        portfolio.setId(UUID.fromString("8a2392ac-7e47-4851-8698-f41a9d51d5e8"));
    }

    PortfolioFundPrice fundPrice(String code, double price, int ownedAmount) {
        PortfolioFundPrice fundPrice = new PortfolioFundPrice();
        fundPrice.setCode(code);
        fundPrice.setTitle(code + " Title");
        fundPrice.setPrice(price);
        fundPrice.setOwnedAmount(ownedAmount);

        return fundPrice;
    }

    List<PortfolioFundPred> getSellPredictions(
        double cash, PortfolioFundPrice... fundPrices
    ) {
        when(fundPriceRepository.findAllLatestByPortfolioId(portfolio.getId(), null))
            .thenReturn(List.of(fundPrices));

        return service.getSellPredictions(portfolio, cash);
    }

    double totalPrice(List<PortfolioFundPred> preds) {
        return preds.stream().mapToDouble(PortfolioFundPred::price).sum();
    }

    @Test
    void givenCash_shouldSplitEquallyAndRoundUp() {
        List<PortfolioFundPred> preds = getSellPredictions(
            1000, fundPrice("AAA", 30, 100), fundPrice("BBB", 70, 100)
        );

        // 500 per fund: ceil(500 / 30) = 17, ceil(500 / 70) = 8
        assertEquals(2, preds.size());
        assertEquals(new PortfolioFundPred("AAA", "AAA Title", 510, 17, 0.51), preds.get(0));
        assertEquals(new PortfolioFundPred("BBB", "BBB Title", 560, 8, 0.56), preds.get(1));
        assertTrue(totalPrice(preds) >= 1000);
    }

    @Test
    void givenExactMultiple_shouldNotOvershoot() {
        List<PortfolioFundPred> preds = getSellPredictions(
            100, fundPrice("AAA", 10, 100), fundPrice("BBB", 25, 100)
        );

        assertEquals(5, preds.get(0).amount());
        assertEquals(2, preds.get(1).amount());
        assertEquals(100, totalPrice(preds), DELTA);
    }

    @Test
    void givenInsufficientOwnedAmount_shouldRedistributeToOtherFunds() {
        List<PortfolioFundPred> preds = getSellPredictions(
            1000, fundPrice("AAA", 10, 20), fundPrice("BBB", 25, 100)
        );

        // AAA can only cover 200 of its 500 share, BBB picks up the other 300
        assertEquals(20, preds.get(0).amount());
        assertEquals(200, preds.get(0).price(), DELTA);
        assertEquals(32, preds.get(1).amount());
        assertEquals(800, preds.get(1).price(), DELTA);
        assertEquals(1000, totalPrice(preds), DELTA);
    }

    @Test
    void givenUnownedFund_shouldExcludeItFromSplit() {
        List<PortfolioFundPred> preds = getSellPredictions(
            100, fundPrice("AAA", 10, 0), fundPrice("BBB", 10, 100)
        );

        assertEquals(new PortfolioFundPred("AAA", "AAA Title", 0, 0, 0), preds.get(0));
        assertEquals(10, preds.get(1).amount());
        assertEquals(100, totalPrice(preds), DELTA);
    }

    @Test
    void givenZeroPrice_shouldExcludeItFromSplit() {
        List<PortfolioFundPred> preds = getSellPredictions(
            100, fundPrice("AAA", 0, 100), fundPrice("BBB", 10, 100)
        );

        assertEquals(0, preds.get(0).amount());
        assertEquals(10, preds.get(1).amount());
    }

    @Test
    void givenCashAboveTotalValue_shouldSellEverything() {
        List<PortfolioFundPred> preds = getSellPredictions(
            1000, fundPrice("AAA", 10, 5), fundPrice("BBB", 20, 3)
        );

        assertEquals(5, preds.get(0).amount());
        assertEquals(3, preds.get(1).amount());
        assertEquals(110, totalPrice(preds), DELTA);
    }

    @Test
    void givenNoFunds_shouldReturnEmptyList() {
        assertTrue(getSellPredictions(1000).isEmpty());
    }

    PortfolioFund portfolioFund(String code, double weight, double normWeight) {
        PortfolioFund fund = new PortfolioFund(code, portfolio.getId());
        fund.setWeight(weight);
        fund.setNormWeight(normWeight);

        return fund;
    }

    PortfolioFundUpdate fundUpdate(String code) {
        PortfolioFundUpdate update = new PortfolioFundUpdate();
        update.setFundCode(code);

        return update;
    }

    Map<String, PortfolioFund> updateFunds(
        Set<PortfolioFundUpdate> updates, PortfolioFund... existing
    ) {
        when(fundRepository.findAllByPortfolioId(portfolio.getId(), Sort.unsorted()))
            .thenReturn(List.of(existing));

        service.updateFunds(portfolio, updates);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<PortfolioFund>> captor = ArgumentCaptor
            .forClass(Iterable.class);
        verify(fundRepository).saveAll(captor.capture());
        verify(fundRepository, never()).findAll();

        Map<String, PortfolioFund> saved = new HashMap<>();
        captor.getValue().forEach(fund -> saved.put(fund.getCode(), fund));

        return saved;
    }

    @Test
    void givenOwnedAmountUpdate_shouldOnlyUpdateOwnedAmountAndKeepWeights() {
        PortfolioFundUpdate update = fundUpdate("AAA");
        update.setOwnedAmount(12);
        update.setMoneySpent(3400.5);

        Map<String, PortfolioFund> saved = updateFunds(
            Set.of(update),
            portfolioFund("AAA", 50, 0.5),
            portfolioFund("BBB", 50, 0.5)
        );

        assertEquals(2, saved.size());

        PortfolioFund aaa = saved.get("AAA");
        assertEquals(12, aaa.getOwnedAmount());
        assertEquals(3400.5, aaa.getMoneySpent());
        assertEquals(50, aaa.getWeight());
        assertEquals(0.5, aaa.getNormWeight(), DELTA);

        assertEquals(0.5, saved.get("BBB").getNormWeight(), DELTA);
    }

    @Test
    void givenNewFund_shouldAddToPortfolioAndNormalizeAllWeights() {
        PortfolioFundUpdate update = fundUpdate("CCC");
        update.setWeight(150f);

        Map<String, PortfolioFund> saved = updateFunds(
            Set.of(update), portfolioFund("AAA", 50, 1)
        );

        assertEquals(2, saved.size());
        assertEquals(portfolio.getId(), saved.get("CCC").getPortfolioId());
        assertEquals(0.25, saved.get("AAA").getNormWeight(), DELTA);
        assertEquals(0.75, saved.get("CCC").getNormWeight(), DELTA);
    }

    @Test
    void givenNoUpdates_shouldRenormalizeRemainingFunds() {
        Map<String, PortfolioFund> saved = updateFunds(
            null, portfolioFund("AAA", 50, 0.25), portfolioFund("BBB", 50, 0.25)
        );

        assertEquals(0.5, saved.get("AAA").getNormWeight(), DELTA);
        assertEquals(0.5, saved.get("BBB").getNormWeight(), DELTA);
    }
}
