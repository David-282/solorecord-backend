package com.solorecord.solorecord_backend.integration;

import com.solorecord.solorecord_backend.notification.sender.NotificationSender;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Test stand-in for the email channel: keeps every message so tests can check who was emailed and read codes. */
public class CapturingSender implements NotificationSender {

    public record Mail(String to, String subject, String body) {}

    private static final Pattern CODE = Pattern.compile("code is (\\d{6})");

    private final List<Mail> sent = new CopyOnWriteArrayList<>();

    @Override
    public void send(String recipientEmail, String recipientName, String subject, String body) {
        sent.add(new Mail(recipientEmail == null ? null : recipientEmail.toLowerCase(), subject, body));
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
