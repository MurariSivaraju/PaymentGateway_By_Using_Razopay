package com.example.paymentgateway.service;

import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Locale;

@Service
public class EmailService {

    private static final Logger logger = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;
    private final TemplateEngine templateEngine;

    @Value("${spring.mail.from}")
    private String fromAddress;

    public EmailService(JavaMailSender mailSender, TemplateEngine templateEngine) {
        this.mailSender = mailSender;
        this.templateEngine = templateEngine;
    }

    /**
     * Send payment success email (plain text + HTML).
     *
     * @throws Exception when sending fails (caller can catch and handle)
     */
    public void sendPaymentSuccessEmail(String toEmail,
                                        String name,
                                        String course,
                                        Long amount,
                                        String razorpayOrderId,
                                        String razorpayPaymentId) throws Exception {
        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(
                message,
                MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
                StandardCharsets.UTF_8.name()
        );

        // Format amount as currency (INR)
        NumberFormat nf = NumberFormat.getCurrencyInstance(new Locale("en", "IN"));
        String amountFormatted = (amount != null) ? nf.format(amount) : "₹0";

        // Prepare Thymeleaf context
        Context context = new Context();
        context.setVariable("name", name);
        context.setVariable("course", course);
        context.setVariable("amount", amountFormatted.replace("\u00A0", " ")); // replace NBSP if any
        context.setVariable("orderId", razorpayOrderId);
        context.setVariable("paymentId", razorpayPaymentId);

        // Render HTML template
        String htmlContent;
        try {
            htmlContent = templateEngine.process("payment-success", context); // expects payment-success.html
        } catch (Exception e) {
            logger.warn("Failed to render HTML template 'payment-success' — falling back to minimal HTML.", e);
            htmlContent = "<html><body>"
                    + "<h3>Payment Successful</h3>"
                    + "<p>Hi " + escapeHtml(name) + ",</p>"
                    + "<p>Thank you for subscribing to " + escapeHtml(course) + ".</p>"
                    + "<p><strong>Order ID:</strong> " + escapeHtml(razorpayOrderId) + "<br/>"
                    + "<strong>Payment ID:</strong> " + escapeHtml(razorpayPaymentId) + "<br/>"
                    + "<strong>Amount:</strong> " + escapeHtml(amountFormatted) + "</p>"
                    + "<p>— Lunovian Technologies</p>"
                    + "</body></html>";
        }

        // Render plain-text template, if available; otherwise create fallback text
        String textContent;
        try {
            textContent = templateEngine.process("payment-success-text", context); // expects payment-success-text (e.g., payment-success.txt)
        } catch (Exception e) {
            logger.info("Plain-text template not found or failed to render; using fallback text body.");
            StringBuilder sb = new StringBuilder();
            sb.append("Payment Successful\n\n");
            sb.append("Hi ").append(name).append(",\n\n");
            sb.append("Thank you for subscribing to ").append(course).append(". Your payment was successful.\n\n");
            sb.append("Order ID: ").append(razorpayOrderId).append("\n");
            sb.append("Payment ID: ").append(razorpayPaymentId).append("\n");
            sb.append("Amount: ").append(amountFormatted).append("\n\n");
            sb.append("If you have any questions, reply to this email.\n\n");
            sb.append("— Lunovian Technologies");
            textContent = sb.toString();
        }

        // Set message fields
        helper.setFrom(fromAddress);
        helper.setTo(toEmail);
        helper.setSubject("Lunovian Technologies — Payment Successful (Order " + razorpayOrderId + ")");

        // Add both plain text and HTML (plain first, HTML as alternative)
        helper.setText(textContent, htmlContent);

        // Optionally attach inline logo if present at /static/images/logo.png
        try {
            ClassPathResource logo = new ClassPathResource("static/images/logo.png");
            if (logo.exists()) {
                helper.addInline("logo.png", logo);
            }
        } catch (Exception e) {
            // not critical — log and continue
            logger.debug("Logo not attached (not found or error).", e);
        }

        // Send email
        mailSender.send(message);
        logger.info("Payment confirmation email sent to {} from {}", toEmail, fromAddress);
    }

    // Minimal HTML escaper for the fallback - keep simple (not a full sanitizer)
    private String escapeHtml(String input) {
        if (input == null) return "";
        return input.replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                    .replace("\"", "&quot;")
                    .replace("'", "&#x27;");
    }
}
