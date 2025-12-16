package com.example.paymentgateway.controller;

import java.util.Scanner;

import com.example.paymentgateway.model.PaymentOrder;
import com.example.paymentgateway.repository.PaymentOrderRepository;
import com.example.paymentgateway.service.EmailService;
import com.example.paymentgateway.service.Msg91SmsService;
import com.example.paymentgateway.service.RazorpayService;
import com.razorpay.Order;
import com.razorpay.RazorpayException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;

import javax.crypto.spec.SecretKeySpec;
import java.util.HashMap;
import java.util.Map;
import java.util.Locale;
import java.text.NumberFormat;

@RestController
@RequestMapping("/payment")
public class PaymentController {

    private final RazorpayService razorpayService;
    private final PaymentOrderRepository orderRepo;
    private final EmailService emailService;
    private final Msg91SmsService smsService;

    @Value("${razorpay.key_id}")
    private String keyId;

    @Value("${razorpay.key_secret}")
    private String keySecret;

    public PaymentController(RazorpayService razorpayService,
                             PaymentOrderRepository orderRepo,
                             EmailService emailService,
                             Msg91SmsService smsService) {
        this.razorpayService = razorpayService;
        this.orderRepo = orderRepo;
        this.emailService = emailService;
        this.smsService = smsService;
    }

    /**
     * Create Razorpay order with dynamic amount entered by the user
     */
    @PostMapping("/create-order")
    public ResponseEntity<?> createOrder(@RequestBody Map<String, String> req) throws RazorpayException {
        String name = req.get("name");
        String email = req.get("email");
        String phone = req.get("phone");
        String course = req.get("course");
        Long amount = Long.parseLong(req.get("amount")); // rupees
        Long amountInPaise = amount * 100; // Razorpay requires paise

        // Save order in DB
        PaymentOrder order = new PaymentOrder();
        order.setName(name);
        order.setEmail(email);
        order.setPhone(phone);
        order.setCourse(course);
        order.setAmount(amount);
        order.setStatus("CREATED");
        orderRepo.save(order);

        // Create Razorpay order
        Order razorOrder = razorpayService.createOrder(amountInPaise, "order_rcptid_" + order.getId());
        order.setRazorpayOrderId(razorOrder.get("id"));
        orderRepo.save(order);

        // Send response to frontend
        Map<String, Object> response = new HashMap<>();
        response.put("razorpayOrderId", razorOrder.get("id"));
        response.put("razorpayKey", keyId);
        response.put("amount", amountInPaise);
        response.put("currency", "INR");

        return ResponseEntity.ok(response);
    }

    /**
     * Verify payment signature after transaction
     */
    @PostMapping("/verify")
    public ResponseEntity<?> verifyPayment(@RequestBody Map<String, String> data) throws Exception {
        String razorpayPaymentId = data.get("razorpay_payment_id");
        String razorpayOrderId = data.get("razorpay_order_id");
        String razorpaySignature = data.get("razorpay_signature");

        String generatedSignature = hmacSHA256(razorpayOrderId + "|" + razorpayPaymentId, keySecret);
        PaymentOrder order = orderRepo.findByRazorpayOrderId(razorpayOrderId);

        if (order == null) {
            return ResponseEntity.status(404).body(Map.of("status", "Order Not Found"));
        }

        if (generatedSignature.equals(razorpaySignature)) {
            order.setRazorpayPaymentId(razorpayPaymentId);
            order.setRazorpaySignature(razorpaySignature);
            order.setStatus("PAID");
            orderRepo.save(order);

            // schedule notifications only after DB commit
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        sendNotificationsSafe(order);
                    }
                });
            } else {
                // fallback if no transaction synchronization is active
                sendNotificationsSafe(order);
            }

            return ResponseEntity.ok(Map.of("status", "success"));
        } else {
            order.setStatus("FAILED");
            orderRepo.save(order);
            return ResponseEntity.status(400).body(Map.of("status", "failed"));
        }
    }

    // helper to send email + sms and swallow exceptions (so API response isn't affected)
    private void sendNotificationsSafe(PaymentOrder order) {
        try {
            emailService.sendPaymentSuccessEmail(
                    order.getEmail(),
                    order.getName(),
                    order.getCourse(),
                    order.getAmount(),
                    order.getRazorpayOrderId(),
                    order.getRazorpayPaymentId()
            );
        } catch (Exception e) {
            // log and continue
            e.printStackTrace();
        }

        try {
            // Prepare SMS text
            String amountStr = NumberFormat.getCurrencyInstance(new Locale("en", "IN")).format(order.getAmount());
            String smsText = "Dear " + order.getName() + ", your payment of " + amountStr +
                    " for " + order.getCourse() + " was successful. Order ID: " + order.getRazorpayOrderId() +
                    " Payment ID: " + order.getRazorpayPaymentId() + ". Thank you.";

            // Normalize phone: remove non-digits; pass to Msg91 service (it will further normalize)
            String cleaned = normalizePhoneForController(order.getPhone());
            smsService.sendSms(cleaned, smsText);

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Normalize phone for passing into Msg91 service:
     * - remove any non-digit chars
     * - if 10 digits -> return as 10-digit (service will add country)
     * - if starts with 91 and length 12 -> return as-is
     * - if starts with + -> return after removing '+'
     */
    private String normalizePhoneForController(String raw) {
        if (raw == null) return null;
        String digits = raw.replaceAll("\\D", "");
        if (digits.length() == 10) {
            return digits;           // 9876543210
        }
        if (digits.length() == 12 && digits.startsWith("91")) {
            return digits;           // 919876543210
        }
        if (digits.length() > 12 && digits.startsWith("91")) {
            return digits;           // keep
        }
        // fallback: return digits (Msg91 service will attempt to normalize)
        return digits;
    }

    /**
     * Generate HMAC SHA256 signature for verification
     */
    private String hmacSHA256(String data, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        SecretKeySpec secretKey = new SecretKeySpec(secret.getBytes(), "HmacSHA256");
        mac.init(secretKey);
        byte[] hash = mac.doFinal(data.getBytes());
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
