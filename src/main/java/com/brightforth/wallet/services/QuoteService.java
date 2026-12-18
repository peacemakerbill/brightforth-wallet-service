package com.brightforth.wallet.services;

import com.brightforth.wallet.exceptions.WalletNotFoundException;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.repositories.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;

/**
 * What a deposit, withdrawal or transfer will cost and deliver, worked out with the same rates and commission the real
 * thing uses, so the person can see it before they confirm. Nothing is saved or moved here.
 */
@Service
@RequiredArgsConstructor
public class QuoteService {

    private static final Set<String> PROVIDERS = Set.of("MPESA", "STRIPE", "PAYPAL", "FLUTTERWAVE", "NOWPAYMENTS");

    private final WalletRepository walletRepository;
    private final CommissionService commissionService;
    private final ExchangeRateService exchangeRateService;

    public record Quote(String type, String provider, BigDecimal amount, String currency, BigDecimal payoutAmount,
                        String payoutCurrency, BigDecimal fee, String feeCurrency, BigDecimal feeUsd,
                        BigDecimal totalUsd, BigDecimal rate, String arrival, boolean enoughBalance,
                        BigDecimal balanceUsd, String note) {
    }

    public Quote quote(String email, String type, String provider, BigDecimal amount, String currency) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Enter an amount greater than zero.");
        }
        Wallet wallet = walletRepository.findByAccountNumber(email)
                .orElseThrow(() -> new WalletNotFoundException("Wallet not found for email: " + email));
        String kind = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        String gateway = provider == null ? "" : provider.trim().toUpperCase(Locale.ROOT);
        String entered = currency == null || currency.isBlank() ? "USD" : currency.trim().toUpperCase(Locale.ROOT);
        BigDecimal balance = wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
        return switch (kind) {
            case "DEPOSIT" -> deposit(gateway, amount, entered, balance);
            case "WITHDRAWAL" -> withdrawal(gateway, amount, entered, balance);
            case "TRANSFER" -> transfer(amount, entered, balance);
            default -> throw new IllegalArgumentException("The type must be DEPOSIT, WITHDRAWAL or TRANSFER.");
        };
    }

    private void requireProvider(String gateway) {
        if (!PROVIDERS.contains(gateway)) {
            throw new IllegalArgumentException("The provider must be one of " + String.join(", ", new java.util.TreeSet<>(PROVIDERS)) + ".");
        }
    }

    private BigDecimal rateOf(String from, String to) {
        if (from.equals(to)) {
            return BigDecimal.ONE;
        }
        try {
            return exchangeRateService.getRate(from, to);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(
                    "The exchange rate for " + from + " to " + to + " is not available right now. Please try again shortly.");
        }
    }

    private Quote deposit(String gateway, BigDecimal amount, String entered, BigDecimal balance) {
        requireProvider(gateway);
        String paid = "MPESA".equals(gateway) ? "KES" : entered;
        BigDecimal credited = exchangeRateService.convert(amount, paid, "USD");
        String note = switch (gateway) {
            case "MPESA" -> "You pay in Kenya shillings. Safaricom may show its own charge on your phone.";
            case "STRIPE" -> "Your card issuer may add its own foreign exchange fee.";
            case "NOWPAYMENTS" -> "Network fees are paid from the wallet you send the crypto from.";
            default -> "The provider may charge its own fee.";
        };
        return new Quote("DEPOSIT", gateway, amount, paid, credited, "USD", BigDecimal.ZERO, "USD", BigDecimal.ZERO,
                credited, rateOf(paid, "USD"), arrival("DEPOSIT", gateway), true, balance, note);
    }

    private Quote withdrawal(String gateway, BigDecimal amount, String entered, BigDecimal balance) {
        requireProvider(gateway);
        String payoutCurrency = switch (gateway) {
            case "MPESA" -> "KES";
            case "FLUTTERWAVE" -> entered;
            default -> "USD";
        };
        BigDecimal payout = exchangeRateService.convert(amount, entered, payoutCurrency);
        BigDecimal commission = commissionService.calculateGatewayCommission(payout);
        BigDecimal totalUsd = exchangeRateService.convert(payout.add(commission), payoutCurrency, "USD");
        BigDecimal feeUsd = exchangeRateService.convert(commission, payoutCurrency, "USD");
        return new Quote("WITHDRAWAL", gateway, amount, entered, payout, payoutCurrency, commission, payoutCurrency,
                feeUsd, totalUsd, rateOf(entered, payoutCurrency), arrival("WITHDRAWAL", gateway),
                balance.compareTo(totalUsd) >= 0, balance,
                "The fee is added on top. The recipient gets the full amount, and your wallet pays the total.");
    }

    private Quote transfer(BigDecimal amount, String entered, BigDecimal balance) {
        BigDecimal usd = exchangeRateService.convert(amount, entered, "USD");
        BigDecimal commission = commissionService.calculateInternalTransferCommission(usd);
        BigDecimal total = usd.add(commission);
        return new Quote("TRANSFER", "WALLET", amount, entered, usd, "USD", commission, "USD", commission, total,
                rateOf(entered, "USD"), "Instant", balance.compareTo(total) >= 0,
                balance, "The fee is added on top. They get the full amount, and your wallet pays the total.");
    }

    private static String arrival(String type, String gateway) {
        if ("DEPOSIT".equals(type)) {
            return switch (gateway) {
                case "MPESA" -> "As soon as you enter your PIN";
                case "STRIPE" -> "Instant";
                case "PAYPAL" -> "Within minutes";
                case "FLUTTERWAVE" -> "Within minutes of approving on your phone";
                default -> "After the network confirms it, usually 10 to 60 minutes";
            };
        }
        return switch (gateway) {
            case "MPESA" -> "Within a minute";
            case "STRIPE" -> "1 to 3 business days to a bank account";
            case "PAYPAL" -> "Within minutes";
            case "FLUTTERWAVE" -> "Within minutes to a day, depending on the bank or network";
            default -> "After the network confirms it, usually 10 to 60 minutes";
        };
    }
}
