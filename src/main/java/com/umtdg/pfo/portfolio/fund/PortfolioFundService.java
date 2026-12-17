package com.umtdg.pfo.portfolio.fund;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import com.umtdg.pfo.SortParameters;
import com.umtdg.pfo.exception.SortByValidationException;
import com.umtdg.pfo.fund.FundService;
import com.umtdg.pfo.fund.price.FundPriceStats;
import com.umtdg.pfo.portfolio.Portfolio;
import com.umtdg.pfo.portfolio.fund.dto.PortfolioFundUpdate;
import com.umtdg.pfo.portfolio.fund.dto.PortfolioFundPred;
import com.umtdg.pfo.portfolio.price.PortfolioFundPrice;
import com.umtdg.pfo.portfolio.price.PortfolioFundPriceRepository;

@Service
public class PortfolioFundService {
    private static final double CASH_EPSILON = 1e-6;

    private final Logger logger = LoggerFactory.getLogger(PortfolioFundService.class);

    private final FundService fundService;

    private final PortfolioFundRepository repository;
    private final PortfolioFundPriceRepository fundPriceRepository;

    public PortfolioFundService(
        FundService fundService,
        PortfolioFundRepository repository,
        PortfolioFundPriceRepository fundPriceRepository
    ) {
        this.fundService = fundService;

        this.repository = repository;
        this.fundPriceRepository = fundPriceRepository;
    }

    public void updateFunds(Portfolio portfolio, Set<PortfolioFundUpdate> updateInfos) {
        UUID portfolioId = portfolio.getId();

        Map<String, PortfolioFund> funds = repository
            .findAllByPortfolioId(portfolioId, Sort.unsorted())
            .stream()
            .collect(Collectors.toMap(PortfolioFund::getCode, Function.identity()));

        if (updateInfos != null) {
            for (PortfolioFundUpdate update : updateInfos) {
                PortfolioFund fund = funds
                    .computeIfAbsent(
                        update.getFundCode(),
                        code -> new PortfolioFund(code, portfolioId)
                    );

                updateFund(fund, update);
            }
        }

        // Normalize weights, also re-normalizes after funds are removed
        double totalWeights = funds
            .values()
            .stream()
            .mapToDouble(PortfolioFund::getWeight)
            .sum();
        for (PortfolioFund fund : funds.values()) {
            fund.setNormWeight(fund.getWeight() / totalWeights);
        }

        repository.saveAll(funds.values());
    }

    public void removeFunds(Portfolio portfolio, List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return;
        }

        repository
            .deleteAllByPortfolioIdAndCodeIn(portfolio.getId(), codes);
    }

    public List<PortfolioFundPrice> getPrices(
        Portfolio portfolio, LocalDate date, SortParameters sortParameters
    )
        throws SortByValidationException {
        Sort sort = null;
        if (sortParameters != null) {
            sort = sortParameters
                .validate(PortfolioFundPrice.ALLOWED_SORT_PROPERTIES, "code");
        }

        UUID id = portfolio.getId();

        logger
            .debug(
                "[PORTFOLIO:{}][DATE:{}] Get all portfolio fund prices",
                id,
                date
            );

        if (date == null) {
            return fundPriceRepository.findAllLatestByPortfolioId(id, sort);
        } else {
            return fundPriceRepository.findAllByPortfolioIdAndDate(id, date);
        }
    }

    public List<FundPriceStats> getPricesWithStats(
        Portfolio portfolio, SortParameters sortParameters
    )
        throws SortByValidationException {
        Set<String> codes = repository
            .findAllFundCodesByPortfolioId(portfolio.getId())
            .stream()
            .collect(Collectors.toSet());
        return fundService.getPricesWithStats(codes, sortParameters);
    }

    public List<PortfolioFundPred> getPredictions(
        Portfolio portfolio, double budget
    ) {
        UUID id = portfolio.getId();
        logger.debug("[PORTFOLIO:{}] Get portfolio predictions", id);

        return fundPriceRepository
            .findAllLatestByPortfolioId(id, null)
            .stream()
            .map(fundPrice -> calculateFundPrediction(fundPrice, budget))
            .toList();
    }

    private PortfolioFundPred calculateFundPrediction(
        PortfolioFundPrice fundPrice, double budget
    ) {
        double unitPrice = fundPrice.getPrice();
        double allocated = budget * fundPrice.getNormalizedWeight();

        int amount = Math
            .max(fundPrice.getMinAmount(), (int) Math.floor(allocated / unitPrice));

        double price = unitPrice * amount;
        double weight = price / budget;

        return new PortfolioFundPred(
            fundPrice.getCode(), fundPrice.getTitle(), price, amount, weight
        );
    }

    public List<PortfolioFundPred> getSellPredictions(
        Portfolio portfolio, double cash
    ) {
        UUID id = portfolio.getId();
        logger.debug("[PORTFOLIO:{}] Get portfolio sell predictions", id);

        List<PortfolioFundPrice> fundPrices = fundPriceRepository
            .findAllLatestByPortfolioId(id, null);
        int[] amounts = calculateSellAmounts(fundPrices, cash);

        return IntStream
            .range(0, fundPrices.size())
            .mapToObj(i -> {
                PortfolioFundPrice fundPrice = fundPrices.get(i);
                double price = fundPrice.getPrice() * amounts[i];

                return new PortfolioFundPred(
                    fundPrice.getCode(),
                    fundPrice.getTitle(),
                    price,
                    amounts[i],
                    price / cash
                );
            })
            .toList();
    }

    private int[] calculateSellAmounts(
        List<PortfolioFundPrice> fundPrices, double cash
    ) {
        int[] amounts = new int[fundPrices.size()];

        List<Integer> sellable = IntStream
            .range(0, fundPrices.size())
            .filter(i -> {
                PortfolioFundPrice fundPrice = fundPrices.get(i);
                return fundPrice.getOwnedAmount() > 0 && fundPrice.getPrice() > 0;
            })
            .boxed()
            .toList();

        // Split the remaining cash equally between funds that still have units
        // left. Funds that run out are dropped and their shortfall is split
        // between the rest in the next round.
        double remaining = cash;
        while (remaining > CASH_EPSILON && !sellable.isEmpty()) {
            double allocated = remaining / sellable.size();
            List<Integer> next = new ArrayList<>();

            for (int i : sellable) {
                PortfolioFundPrice fundPrice = fundPrices.get(i);
                double unitPrice = fundPrice.getPrice();
                int available = fundPrice.getOwnedAmount() - amounts[i];

                int amount = Math
                    .min(available, (int) Math.ceil(allocated / unitPrice));

                amounts[i] += amount;
                remaining -= amount * unitPrice;

                if (amount < available) {
                    next.add(i);
                }
            }

            sellable = next;
        }

        return amounts;
    }

    private void updateFund(PortfolioFund fund, PortfolioFundUpdate update) {
        Float weight = update.getWeight();
        if (weight != null) {
            fund.setWeight(weight);
        }

        Integer minAmount = update.getMinAmount();
        if (minAmount != null) {
            fund.setMinAmount(minAmount);
        }

        Integer ownedAmount = update.getOwnedAmount();
        if (ownedAmount != null) {
            fund.setOwnedAmount(ownedAmount);
        }

        Double moneySpent = update.getMoneySpent();
        if (moneySpent != null) {
            fund.setMoneySpent(moneySpent);
        }
    }
}
