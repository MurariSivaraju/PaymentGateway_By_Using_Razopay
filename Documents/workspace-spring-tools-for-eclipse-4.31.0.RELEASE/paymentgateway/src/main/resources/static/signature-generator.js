// signature-generator.js
// Generates Razorpay HMAC SHA256 signature using CryptoJS

function generateSignature(orderId, paymentId, secret) {
    if (!orderId || !paymentId || !secret) {
        console.error("Missing orderId, paymentId or secret");
        return null;
    }

    const message = orderId + "|" + paymentId;

    // Generate HMAC SHA256 signature
    const hash = CryptoJS.HmacSHA256(message, secret);
    const signature = hash.toString(CryptoJS.enc.Hex);

    console.log("Generated Signature:", signature);
    return signature;
}

// For testing in browser console:
window.generateSignature = generateSignature;
