package com.example.paymentgateway.service;

import org.springframework.stereotype.Service;

import java.text.NumberFormat;
import java.util.Locale;

@Service
public class PaymentNotificationService {

    private final EmailService emailService;
    private final Msg91SmsService msg91SmsService;

    public PaymentNotificationService(EmailService emailService,
                                      Msg91SmsService msg91SmsService) {
        this.emailService = emailService;
        this.msg91SmsService = msg91SmsService;
    }

    public void notifyPaymentSuccess(String toEmail,
                                     String phoneNumber,
                                     String name,
                                     String course,
                                     Long amount,
                                     String razorpayOrderId,
                                     String razorpayPaymentId) {

        // 1. Send EMAIL
        try {
            emailService.sendPaymentSuccessEmail(
                    toEmail,
                    name,
                    course,
                    amount,
                    razorpayOrderId,
                    razorpayPaymentId
            );
        } catch (Exception e) {
            e.printStackTrace();
        }

        // 2. Send SMS
        String amountStr = NumberFormat.getCurrencyInstance(new Locale("en","IN")).format(amount);

        String sms = String.format(
                "Hi %s, your payment of %s for %s was successful. Order: %s, Payment: %s",
                name, amountStr, course, razorpayOrderId, razorpayPaymentId
        );

        msg91SmsService.sendSms(phoneNumber, sms);
    }
}
