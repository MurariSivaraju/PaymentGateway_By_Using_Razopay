package com.example.paymentgateway.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import com.example.paymentgateway.model.PaymentOrder;

public interface PaymentOrderRepository extends JpaRepository<PaymentOrder, Long> {
    PaymentOrder findByRazorpayOrderId(String razorpayOrderId);
}
