package com.example.paymentgateway.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.*;

@Service
public class Msg91SmsService {

    private static final Logger logger = LoggerFactory.getLogger(Msg91SmsService.class);

    private final RestTemplate rest;
    private final String authKey;
    private final String sender;
    private final String baseUrl;
    private final String country;
    private final String route;

    public Msg91SmsService(RestTemplateBuilder builder,
                           @Value("${msg91.authkey}") String authKey,
                           @Value("${msg91.sender}") String sender,
                           @Value("${msg91.base-url}") String baseUrl,
                           @Value("${msg91.country}") String country,
                           @Value("${msg91.route}") String route) {
        this.rest = builder
                .setConnectTimeout(Duration.ofSeconds(10))
                .setReadTimeout(Duration.ofSeconds(10))
                .build();
        this.authKey = authKey;
        this.sender = sender;
        this.baseUrl = baseUrl;
        this.country = country;
        this.route = route;
    }

    private String normalizePhone(String raw) {
        if (raw == null) return null;
        String p = raw.trim().replaceAll("[\\s\\-()]", "");
        if (p.startsWith("+")) return p.replaceFirst("\\+", "");
        if (p.length() == 11 && p.startsWith("0")) p = p.substring(1);
        if (p.length() == 10) return country + p; // e.g., 9198xxxx...
        return p;
    }

    /**
     * Send a plain SMS using MSG91 One API (v2 example). 
     * Returns true if request accepted (2xx). 
     * You should parse response body for msgid/status for production.
     */
    public boolean sendSms(String rawMobile, String message) {
        try {
            String to = normalizePhone(rawMobile);
            if (to == null || to.isEmpty()) {
                logger.error("Invalid mobile number: {}", rawMobile);
                return false;
            }

            String url = baseUrl + "/api/v2/sendsms";
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.add("authkey", authKey);

            // Build payload matching MSG91 v2 format
            Map<String, Object> smsObj = new LinkedHashMap<>();
            smsObj.put("message", message);
            smsObj.put("to", Collections.singletonList(to));

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("sender", sender);
            body.put("route", route);       // confirm correct route for transactional/OTP
            body.put("country", country);
            body.put("sms", Collections.singletonList(smsObj));

            HttpEntity<Map<String, Object>> httpEntity = new HttpEntity<>(body, headers);
            ResponseEntity<String> resp = rest.postForEntity(url, httpEntity, String.class);

            logger.info("MSG91 sendSms response: status={}, body={}", resp.getStatusCodeValue(), resp.getBody());
            return resp.getStatusCode().is2xxSuccessful();

        } catch (HttpClientErrorException e) {
            logger.error("MSG91 HttpClientError: status={}, body={}", e.getStatusCode(), e.getResponseBodyAsString());
            return false;
        } catch (Exception ex) {
            logger.error("Failed to call MSG91 sendSms", ex);
            return false;
        }
    }

    /**
     * Optional: Use the OTP API endpoint (recommended for verification flows).
     * The exact endpoints and payloads differ across versions; adapt to the version shown in your dashboard.
     * Example for a v5-like OTP send:
     */
    public Optional<String> sendOtp(String rawMobile, String templateId) {
        try {
            String to = normalizePhone(rawMobile);
            if (to == null || to.isEmpty()) {
                logger.error("Invalid mobile number: {}", rawMobile);
                return Optional.empty();
            }

            String url = baseUrl + "/api/v5/otp"; // confirm exact path in dashboard
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.add("authkey", authKey);

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("mobile", to);
            body.put("template_id", templateId);

            HttpEntity<Map<String, Object>> httpEntity = new HttpEntity<>(body, headers);
            ResponseEntity<Map> resp = rest.postForEntity(url, httpEntity, Map.class);

            logger.info("MSG91 sendOtp response: status={}, body={}", resp.getStatusCodeValue(), resp.getBody());
            if (resp.getStatusCode().is2xxSuccessful() && resp.getBody() != null) {
                // Parse txn or id according to response shape. Example: { "type":"success", "message":"OTP sent", "txnId":"12345" }
                Object txn = resp.getBody().get("txnId");
                return Optional.ofNullable(txn != null ? txn.toString() : null);
            }
            return Optional.empty();

        } catch (HttpClientErrorException e) {
            logger.error("MSG91 OTP HttpClientError: status={}, body={}", e.getStatusCode(), e.getResponseBodyAsString());
            return Optional.empty();
        } catch (Exception ex) {
            logger.error("Failed to call MSG91 sendOtp", ex);
            return Optional.empty();
        }
    }

    /**
     * Optional: verify OTP (example)
     */
    public boolean verifyOtp(String rawMobile, String otp, String txnId) {
        try {
            String to = normalizePhone(rawMobile);
            String url = baseUrl + "/api/v5/otp/verify";
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.add("authkey", authKey);

            Map<String, Object> body = new LinkedHashMap<>();
            // some APIs expect { "mobile": "9198...", "otp":"123456", "txnId":"..." }
            body.put("mobile", to);
            body.put("otp", otp);
            if (txnId != null) body.put("txnId", txnId);

            ResponseEntity<Map> resp = rest.postForEntity(url, new HttpEntity<>(body, headers), Map.class);
            logger.info("MSG91 verifyOtp response: status={}, body={}", resp.getStatusCodeValue(), resp.getBody());
            // parse response body for success key (provider specific)
            if (resp.getStatusCode().is2xxSuccessful() && resp.getBody() != null) {
                Object type = resp.getBody().get("type");
                return type != null && "success".equalsIgnoreCase(type.toString());
            }
            return false;

        } catch (HttpClientErrorException e) {
            logger.error("MSG91 verifyOtp HttpClientError: status={}, body={}", e.getStatusCode(), e.getResponseBodyAsString());
            return false;
        } catch (Exception ex) {
            logger.error("Failed to call MSG91 verifyOtp", ex);
            return false;
        }
    }
}
