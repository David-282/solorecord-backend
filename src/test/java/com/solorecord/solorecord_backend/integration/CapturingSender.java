package com.solorecord.solorecord_backend.integration;

import com.solorecord.solorecord_backend.notification.sender.NotificationSender;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Test stand-in for the email channel: keeps every message so tests can check who was emailed and read codes. */
public class CapturingSender implements NotificationSender {

    public record Mail(String to, String subject, String body) {}

    private static final Pattern CODE = Pattern.compile("code is (\\d{6})");

    private final List<Mail> sent = new CopyOnWriteArrayList<>();

    private final Map<String, AtomicInteger> failuresLeft = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> attempts = new ConcurrentHashMap<>();

    @Override
    public void send(String recipientEmail, String recipientName, String subject, String body) {
        String to = recipientEmail == null ? null : recipientEmail.toLowerCase();
        if (to != null) {
            attempts.computeIfAbsent(to, k -> new AtomicInteger()).incrementAndGet();
            AtomicInteger left = failuresLeft.get(to);
            if (left != null && left.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
                throw new IllegalStateException("simulated send failure");
            }
        }
        sent.add(new Mail(to, subject, body));
    }

    /** Makes the next sends to this address fail, to test retries. */
    public void failNext(String email, int times) {
        failuresLeft.put(email.toLowerCase(), new AtomicInteger(times));
    }

    public void stopFailing(String email) {
        failuresLeft.remove(email.toLowerCase());
    }

    /** How many times a send to this address has been tried, failed or not. */
    public int attemptsTo(String email) {
        AtomicInteger n = attempts.get(email.toLowerCase());
        return n == null ? 0 : n.get();
    }

    public List<Mail> sentTo(String email) {
        return sent.stream().filter(m -> email.equalsIgnoreCase(m.to())).toList();
    }

    /** Newest verification code sent to this address, or null if none has arrived yet. */
    public String latestCode(String email) {
        List<Mail> mails = sentTo(email);
        for (int i = mails.size() - 1; i >= 0; i--) {
            Matcher m = CODE.matcher(mails.get(i).body());
            if (m.find()) {
                return m.group(1);
            }
        }
        return null;
    }
}
