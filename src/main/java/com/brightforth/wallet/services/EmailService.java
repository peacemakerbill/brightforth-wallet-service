package com.brightforth.wallet.services;

import java.util.Locale;
import java.math.RoundingMode;
import java.math.BigDecimal;
import com.brightforth.wallet.utils.TransactionWording;
import com.brightforth.wallet.models.Disbursement;
import com.brightforth.wallet.models.Deposit;
import com.brightforth.wallet.utils.EmailAssets;
import com.brightforth.wallet.utils.EmailTemplates;
import com.brightforth.wallet.utils.HtmlText;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.time.LocalDateTime;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * Renders and sends transactional emails (deposit confirmations,
 * disbursement success/failure, transfers, payments) from plain HTML
 * templates stored as classpath resources under templates/email/.
 *
 * Every public method here runs asynchronously (@Async, enabled via
 * AsyncConfig) - sending an email involves a real SMTP round-trip, and
 * without this, that latency would sit directly in the HTTP response
 * time for whatever action triggered it. The caller gets its own
 * response back immediately; the email is dispatched on a separate
 * thread shortly after.
 *
 * Templates use simple {{placeholder}} string substitution, not a real
 * templating engine - deliberate, see earlier reasoning. To still
 * support OPTIONAL detail rows (gateway, exchange rate, sender/recipient
 * name, account info, provider receipt) without a real conditional
 * syntax, each template has a single {{extraRows}} placeholder that this
 * class populates with zero or more pre-built <tr> HTML fragments - see
 * row()/rows() below. A row whose value is null/blank contributes
 * nothing at all, so the placeholder is simply empty when a piece of
 * data doesn't apply (e.g. no exchange rate for a USD-native gateway).
 *
 * NO MASKING - every value (phone number, email, contact info) is shown
 * in full, exactly as the caller supplies it.
 *
 * NAMES: DepositDetails/DisbursementDetails below carry senderName and
 * recipientName/senderName respectively, resolved via UserNameResolver
 * (a thin wrapper over the auth service). Deliberately ONLY the resolved
 * name is ever passed in here - never active, verified, or role from the
 * auth service's response; those fields are never even seen by this
 * class, let alone rendered in an email or saved anywhere via it.
 *
 * Every send is wrapped in try/catch and only logged on failure - a
 * failed email must NEVER fail the transaction it's notifying about.
 *
 * Depends on spring-boot-starter-mail being on the classpath - this
 * config already exists in application.yml (spring.mail.*), which
 * implies the dependency is present, but that wasn't independently
 * confirmed by viewing pom.xml/build.gradle directly.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;

    @Value("${app.url:http://localhost:2000}")
    private String appUrl;

    /** The auth service's open page. The button in each email goes there, so the app opens when there is one on the device. */
    @Value("${app.open-url:http://localhost:9101/api/v1/auth/open}")
    private String openUrl;

    @Value("${app.support-email:support@brightforth.com}")
    private String supportEmail;

    private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy, h:mm a");

    /** The same look as the fixed detail rows in every template, see {{extraRows}}. */
    private static final String ROW_HTML =
            "<tr><td style=\"padding:12px 18px;width:38%%;border-top:1px solid #ECECEF;font:600 12px/1.5 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;letter-spacing:.04em;text-transform:uppercase;color:#62626C;vertical-align:top;\">%s</td><td style=\"padding:12px 18px;border-top:1px solid #ECECEF;font:600 14px/1.5 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#101014;word-break:break-word;\">%s</td></tr>";

    /**
     * Optional extra detail rows for a deposit confirmation - bundled
     * into one record rather than a long, ever-growing positional
     * parameter list. Any field left null simply doesn't render as a row.
     *
     * gateway: provider name (e.g. "M-Pesa") - null if not applicable.
     * exchangeRateInfo: pre-formatted, e.g. "1 KES = 0.0077 USD" - null
     * when no conversion applied (a USD-native gateway).
     * rawSource: phone number / email the deposit came from, shown in
     * full - null if not applicable.
     * senderName: the PAYING party's name, when the gateway's own
     * callback provides one (confirmed for M-Pesa C2B) - null for a
     * self-deposit or a gateway with no equivalent field.
     * providerReference: the gateway's OWN transaction id/receipt number
     * - distinct from the "reference" argument, which is brightforth's own
     * internal tracking id (for M-Pesa STK specifically, that's the long
     * checkoutRequestId the customer never sees; this is the short
     * receipt number their own M-Pesa SMS shows them).
     * recipientName/accountNumber/accountId: the WALLET OWNER's own
     * identity - resolved via UserNameResolver and read directly off the
     * Wallet entity, respectively.
     */
    public record DepositDetails(
            String gateway, String exchangeRateInfo, String rawSource,
            String senderName, String providerReference,
            String recipientName, String accountNumber, String accountId) {
        public static DepositDetails empty() {
            return new DepositDetails(null, null, null, null, null, null, null, null);
        }
    }

    /**
     * Optional extra detail rows for a disbursement email.
     * senderName/accountNumber/accountId: the WALLET OWNER's own identity
     * (they're the one sending money out, for a disbursement).
     */
    public record DisbursementDetails(
            String gateway, String exchangeRateInfo,
            String senderName, String accountNumber, String accountId) {
        public static DisbursementDetails empty() {
            return new DisbursementDetails(null, null, null, null, null);
        }
    }

    /**
     * @Async here (and on every other public method in this class) - NOT
     * on the private send() helper below, since @Async only takes effect
     * on calls that go through Spring's proxy, and send() is only ever
     * called from within this same class (a self-invocation, which
     * bypasses the proxy entirely and would make @Async silently do
     * nothing). Requires AsyncConfig's @EnableAsync to actually take
     * effect at all.
     */
    @Async
    public void sendDepositConfirmation(String toEmail, Deposit deposit, String newBalance, DepositDetails details) {
        String currency = deposit.getCurrency().name();
        String amount = deposit.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString();
        String method = TransactionWording.method(deposit);
        String paid = TransactionWording.paidAmount(deposit);
        String from = TransactionWording.phone(details.rawSource());
        String summary = currency + " " + amount + (paid == null ? "" : " (" + paid + " paid)") + " was added to your wallet"
                + (method == null ? "" : ". Paid by " + method)
                + (from == null || from.isBlank() ? "." : ", from " + from + ".");
        Map<String, String> vars = new HashMap<>();
        vars.put("amount", amount);
        vars.put("currency", currency);
        vars.put("reference", deposit.getReference());
        vars.put("newBalance", newBalance);
        vars.put("summary", summary);
        vars.put("extraRows", rows(
                "Payment method", method,
                TransactionWording.sourceLabel(deposit), from,
                "Sender name", details.senderName(),
                "Amount paid", paid,
                "Exchange rate used", details.exchangeRateInfo(),
                deposit.getProvider() != null && deposit.getProvider().equalsIgnoreCase("MPESA") ? "M-Pesa receipt" : "Provider receipt",
                details.providerReference(),
                "Wallet owner", details.recipientName(),
                "Wallet account", details.accountNumber(),
                "Wallet ID", details.accountId()
        ));
        heading(vars, "Deposit", "Deposit received", summary);
        send(toEmail, "Brightforth: deposit received", "deposit-confirmation-email.html", vars);
    }

    /** newBalance is null for a company payment, which has no wallet behind it. */
    @Async
    public void sendDisbursementSuccess(String toEmail, Disbursement d, String newBalance, DisbursementDetails details) {
        String amount = d.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString();
        String received = TransactionWording.nativeAmount(d);
        String name = TransactionWording.registeredName(d);
        BigDecimal total = TransactionWording.total(d);
        boolean business = TransactionWording.paysABusiness(d);
        String summary = d.getCurrency() + " " + amount + (received == null ? "" : " (" + received + ")")
                + (business ? " was paid from " : " was sent from ")
                + (d.getWalletId() == null ? "the company account" : "your wallet")
                + " to " + TransactionWording.destinationLabel(d) + " " + TransactionWording.destination(d)
                + (name == null ? "." : ", registered to " + name + ".");
        Map<String, String> vars = new HashMap<>();
        vars.put("amount", amount);
        vars.put("currency", d.getCurrency());
        vars.put("destinationLabel", TransactionWording.destinationLabel(d));
        vars.put("destination", TransactionWording.destination(d));
        vars.put("reference", d.getReference());
        vars.put("summary", summary);
        vars.put("extraRows", rows(
                "Sent through", TransactionWording.method(d),
                "Registered name", name,
                "Account number at paybill", d.getDestinationAccount(),
                "Amount received", received,
                "Exchange rate used", details.exchangeRateInfo(),
                "Fee", total == null ? null : TransactionWording.money(d.getCurrency(), total.subtract(d.getAmount())),
                "Total taken from wallet", d.getWalletId() == null ? null
                        : d.getTotalDebitedUsd() != null ? TransactionWording.money("USD", d.getTotalDebitedUsd())
                        : total == null ? null : TransactionWording.money(d.getCurrency(), total),
                "New wallet balance", newBalance == null ? null : "USD " + newBalance,
                "M-Pesa receipt", d.getMpesaReceipt(),
                "Sender name", details.senderName(),
                "Wallet account", details.accountNumber(),
                "Wallet ID", details.accountId()
        ));
        String title = business ? "Payment sent" : "Withdrawal sent";
        heading(vars, business ? "Payment" : "Withdrawal", title, summary);
        send(toEmail, "Brightforth: " + title.toLowerCase(Locale.ROOT), "disbursement-success-email.html", vars);
    }

    @Async
    public void sendDisbursementFailed(String toEmail, Disbursement d, String reason, DisbursementDetails details) {
        String amount = d.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString();
        String received = TransactionWording.nativeAmount(d);
        boolean business = TransactionWording.paysABusiness(d);
        String summary = "Your " + (business ? "payment" : "withdrawal") + " of " + d.getCurrency() + " " + amount
                + (received == null ? "" : " (" + received + ")") + " to " + TransactionWording.destinationLabel(d) + " "
                + TransactionWording.destination(d) + " could not be completed.";
        Map<String, String> vars = new HashMap<>();
        vars.put("amount", amount);
        vars.put("currency", d.getCurrency());
        vars.put("reason", reason);
        vars.put("summary", summary);
        vars.put("extraRows", rows(
                TransactionWording.destinationLabel(d), TransactionWording.destination(d),
                "Sent through", TransactionWording.method(d),
                "Registered name", TransactionWording.registeredName(d),
                "Account number at paybill", d.getDestinationAccount(),
                "Amount", received,
                "Reference", d.getReference(),
                "Sender name", details.senderName(),
                "Wallet account", details.accountNumber(),
                "Wallet ID", details.accountId()
        ));
        String title = business ? "Payment not completed" : "Withdrawal not completed";
        heading(vars, business ? "Payment" : "Withdrawal", title, summary);
        send(toEmail, "Brightforth: " + title.toLowerCase(Locale.ROOT), "disbursement-failed-email.html", vars);
    }

    /**
     * Sent to BOTH parties of an internal wallet-to-wallet transfer, once
     * each, with different wording per direction - one shared template
     * (transfer-notification-email.html) rather than two near-duplicate
     * files, since the only real difference is a handful of labels, not
     * the overall layout.
     *
     * counterpartyEmail shown exactly as given, no masking.
     * counterpartyName: the other party's full name, resolved via
     * UserNameResolver by the caller (TransferService) - may still be
     * null/blank if that lookup failed or the account has no name on
     * file; the row simply doesn't render in that case.
     *
     * @param isSenderCopy true for the copy sent to whoever sent the
     *                      money, false for the copy sent to whoever
     *                      received it.
     */
    @Async
    public void sendTransferNotification(String toEmail, String amount, String currency,
                                          String counterpartyEmail, String counterpartyName,
                                          String reference, boolean isSenderCopy,
                                          String description, String fee, String newBalance) {
        Map<String, String> vars = new HashMap<>();
        vars.put("amount", amount);
        vars.put("currency", currency);
        vars.put("counterpartyEmail", counterpartyEmail);
        vars.put("reference", reference);
        vars.put("extraRows", rows(
                isSenderCopy ? "Recipient name" : "Sender name", counterpartyName,
                "Sent through", "Brightforth wallet to Brightforth wallet",
                "Note", description,
                "Fee", fee == null ? null : currency + " " + fee,
                "New wallet balance", newBalance == null ? null : currency + " " + newBalance
        ));

        if (isSenderCopy) {
            vars.put("headline", "Money Sent");
            vars.put("amountLabel", "Amount Sent");
            vars.put("counterpartyLabel", "Sent To");
        } else {
            vars.put("headline", "Money Received");
            vars.put("amountLabel", "Amount Received");
            vars.put("counterpartyLabel", "Received From");
        }

        String summary = (isSenderCopy ? "You sent " : "You received ") + currency + " " + amount
                + (isSenderCopy ? " from your wallet to the Brightforth wallet of " : " into your wallet from the Brightforth wallet of ")
                + (counterpartyName == null || counterpartyName.isBlank() ? counterpartyEmail : counterpartyName + " (" + counterpartyEmail + ")") + ".";
        vars.put("summary", summary);
        heading(vars, "Transfer", vars.get("headline"), summary);
        String subject = "Brightforth: " + (isSenderCopy ? "transfer sent" : "transfer received");
        send(toEmail, subject, "transfer-notification-email.html", vars);
    }

    /**
     * For a Payment (wallet deducted for a service - e.g. a booking fee),
     * not a Disbursement - genuinely different wording, hence its own
     * template rather than reusing disbursement-success-email.html's
     * static "Withdrawal Successful" text. No gateway/exchange-rate
     * fields - this is an internal deduction with no external gateway
     * involved. senderName/accountNumber/accountId are the wallet
     * owner's own identity (they're the one paying).
     */
    @Async
    public void sendPaymentConfirmation(String toEmail, String amount, String currency,
                                         String service, String reference,
                                         String senderName, String accountNumber, String accountId,
                                         String description, String newBalance) {
        Map<String, String> vars = new HashMap<>();
        vars.put("amount", amount);
        vars.put("currency", currency);
        vars.put("service", service);
        vars.put("reference", reference);
        vars.put("extraRows", rows(
                "Paid from", "Brightforth wallet balance",
                "Payment for", description,
                "New wallet balance", newBalance == null ? null : currency + " " + newBalance,
                "Sender name", senderName,
                "Wallet account", accountNumber,
                "Wallet ID", accountId
        ));
        String summary = currency + " " + amount + " was paid from your wallet balance to Brightforth for " + service + ".";
        vars.put("summary", summary);
        heading(vars, "Payment", "Payment confirmed", summary);
        send(toEmail, "Brightforth: payment confirmed", "payment-confirmation-email.html", vars);
    }

    private void send(String toEmail, String subject, String templateFile, Map<String, String> vars) {
        if (toEmail == null || toEmail.isBlank()) {
            log.warn("Skipping email '{}' - no recipient email address available", subject);
            return;
        }

        // Added automatically here, not by each caller - the moment the
        // email is actually dispatched, not when the underlying
        // transaction happened (those can differ slightly if sending is
        // ever delayed/retried), and this guarantees every template gets
        // it consistently rather than relying on each call site to
        // remember to pass one.
        vars.put("timestamp", LocalDateTime.now().format(TIMESTAMP_FORMAT));
        vars.putIfAbsent("appUrl", openUrl == null || openUrl.isBlank() ? appUrl : openUrl);
        vars.putIfAbsent("supportEmail", supportEmail);
        vars.put("year", String.valueOf(Year.now().getValue()));

        try {
            String html = EmailTemplates.page(templateFile, vars);

            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(HtmlText.plain(html), html);
            EmailAssets.attach(helper, html);

            mailSender.send(message);
            log.info("Email sent: subject='{}' to={}", subject, toEmail);
        } catch (Exception e) {
            // Deliberately caught broadly and only logged - see class javadoc.
            log.error("Failed to send email: subject='{}' to={}", subject, toEmail, e);
        }
    }

    private static void heading(Map<String, String> vars, String eyebrow, String title, String preheader) {
        vars.put("eyebrow", eyebrow);
        vars.put("title", title);
        vars.put("preheader", preheader);
    }

    // Optional-row building (see class javadoc on {{extraRows}})

    /** Builds zero or more <tr> rows from label/value pairs, in order, skipping any pair whose value is null/blank entirely - no empty row ever renders. */
    private static String rows(String... labelValuePairs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < labelValuePairs.length - 1; i += 2) {
            sb.append(row(labelValuePairs[i], labelValuePairs[i + 1]));
        }
        return sb.toString();
    }

    private static String row(String label, String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return String.format(ROW_HTML, HtmlUtils.htmlEscape(label), HtmlUtils.htmlEscape(value));
    }
}