package com.brightforth.wallet.utils;

import com.brightforth.wallet.models.Deposit;
import com.brightforth.wallet.models.Disbursement;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** The words an email uses for where money came from or went, read from the transaction itself. */
public final class TransactionWording {

    private TransactionWording() {
    }

    /** The service the money left through, such as "M-Pesa to phone" or "M-Pesa till (Buy Goods)". */
    public static String method(Disbursement d) {
        String channel = upper(d.getChannel());
        return switch (channel) {
            case "B2C" -> "M-Pesa, sent to a phone";
            case "B2C_POCHI" -> "M-Pesa Pochi la Biashara";
            case "B2B", "B2B_WALLET" -> switch (upper(d.getDestinationKind())) {
                case "TILL" -> "M-Pesa till payment (Buy Goods)";
                case "PAYBILL" -> "M-Pesa paybill payment";
                default -> "M-Pesa business payment";
            };
            case "FLUTTERWAVE_BANK" -> "Bank transfer (Flutterwave)";
            case "FLUTTERWAVE_MOBILE_MONEY" -> "Mobile money (Flutterwave)";
            default -> switch (upper(d.getProvider())) {
                case "PAYPAL" -> "PayPal";
                case "STRIPE" -> "Bank payout (Stripe)";
                case "NOWPAYMENTS" -> "Cryptocurrency (NOWPayments)";
                case "FLUTTERWAVE" -> "Flutterwave transfer";
                case "MPESA" -> "M-Pesa";
                default -> blankToNull(d.getProvider());
            };
        };
    }

    /** What the destination is: an M-Pesa number, a till number, a PayPal account and so on. */
    public static String destinationLabel(Disbursement d) {
        String channel = upper(d.getChannel());
        return switch (channel) {
            case "B2C" -> "M-Pesa number";
            case "B2C_POCHI" -> "Pochi la Biashara number";
            case "B2B", "B2B_WALLET" -> switch (upper(d.getDestinationKind())) {
                case "TILL" -> "Till number";
                case "PAYBILL" -> "Paybill number";
                default -> "Till or paybill number";
            };
            case "FLUTTERWAVE_BANK" -> "Bank code and account";
            case "FLUTTERWAVE_MOBILE_MONEY" -> "Network and mobile money number";
            default -> switch (upper(d.getProvider())) {
                case "PAYPAL" -> "PayPal account";
                case "STRIPE" -> "Stripe payout account";
                case "NOWPAYMENTS" -> "Crypto wallet address";
                default -> "Destination";
            };
        };
    }

    public static String destination(Disbursement d) {
        String value = d.getDestination() == null ? "" : d.getDestination().trim();
        String channel = upper(d.getChannel());
        return channel.equals("B2C") || channel.equals("B2C_POCHI") ? phone(value) : value;
    }

    public static boolean paysABusiness(Disbursement d) {
        return upper(d.getChannel()).startsWith("B2B");
    }

    /** The name the provider holds for whoever was paid, without the number it often puts in front. Null when unknown. */
    public static String registeredName(Disbursement d) {
        String name = blankToNull(d.getReceiverName());
        if (name == null) {
            name = blankToNull(d.getVerifiedRecipientName());
        }
        return name == null ? null : blankToNull(name.replaceFirst("^[+0-9*]+\\s*-\\s*", ""));
    }

    /** What arrived in the recipient's own currency, when that is not the currency the wallet is held in. */
    public static String nativeAmount(Disbursement d) {
        if (d.getNativeAmount() == null || d.getNativeCurrency() == null || d.getNativeCurrency().equalsIgnoreCase(d.getCurrency())) {
            return null;
        }
        return money(d.getNativeCurrency(), d.getNativeAmount());
    }

    /** What the wallet paid in all, or null when no fee was added on top of the amount. */
    public static BigDecimal total(Disbursement d) {
        BigDecimal total = "USD".equalsIgnoreCase(d.getCurrency()) && d.getTotalDebitedUsd() != null
                ? d.getTotalDebitedUsd() : d.getTotalDebited();
        return total == null || d.getAmount() == null || total.compareTo(d.getAmount()) <= 0 ? null : total;
    }

    public static String money(String currency, BigDecimal amount) {
        return amount == null ? null : currency.toUpperCase(Locale.ROOT) + " " + amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /** How the money was paid in, such as "M-Pesa STK push" or "M-Pesa paybill payment". */
    public static String method(Deposit d) {
        String channel = upper(d.getChannel());
        return switch (channel) {
            case "MPESA_STK" -> "M-Pesa prompt on your phone (STK push)";
            case "MPESA_C2B", "MPESA_C2B_PULL_RECOVERY" -> "M-Pesa paybill payment";
            case "STRIPE_CARD" -> "Card (Stripe)";
            case "PAYPAL_ORDER" -> "PayPal";
            case "NOWPAYMENTS_CRYPTO" -> "Cryptocurrency (NOWPayments)";
            case "FLUTTERWAVE_MOBILE_MONEY" -> "Mobile money (Flutterwave)";
            default -> channel.startsWith("FLUTTERWAVE") ? "Flutterwave" : blankToNull(d.getProvider());
        };
    }

    public static String sourceLabel(Deposit d) {
        String channel = upper(d.getChannel());
        if (channel.startsWith("MPESA")) {
            return "Paid from M-Pesa number";
        }
        if (channel.startsWith("PAYPAL")) {
            return "Paid from PayPal account";
        }
        return channel.endsWith("MOBILE_MONEY") ? "Paid from mobile money number" : "Paid from";
    }

    /** What was paid, in the currency it was paid in, when that differs from what was credited. */
    public static String paidAmount(Deposit d) {
        if (d.getPriceAmount() == null || d.getPriceCurrency() == null || d.getCurrency() == null
                || d.getPriceCurrency().equalsIgnoreCase(d.getCurrency().name())) {
            return null;
        }
        return money(d.getPriceCurrency(), d.getPriceAmount());
    }

    /** A Kenyan number with its country code, as given when it is anything else (Safaricom sometimes masks or hashes it). */
    public static String phone(String value) {
        return value != null && value.matches("254\\d{9}") ? "+" + value : value;
    }

    private static String upper(String value) {
        return value == null ? "" : value.toUpperCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
