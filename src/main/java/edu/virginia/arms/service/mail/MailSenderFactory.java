package edu.virginia.arms.service.mail;

import edu.virginia.arms.entity.EmailConnector;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

import java.util.Properties;

/** Builds an SMTP client from an email connector. */
@Component
public class MailSenderFactory {

    /** A relay that stops answering must not hold up the scheduler. */
    private static final String TIMEOUT_MS = "15000";

    public JavaMailSender forConnector(EmailConnector connector) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(connector.getSmtpHost());
        sender.setPort(connector.getSmtpPort() != null ? connector.getSmtpPort() : 587);
        sender.setDefaultEncoding("UTF-8");

        Properties properties = sender.getJavaMailProperties();
        properties.put("mail.smtp.connectiontimeout", TIMEOUT_MS);
        properties.put("mail.smtp.timeout", TIMEOUT_MS);
        properties.put("mail.smtp.writetimeout", TIMEOUT_MS);
        if (Boolean.TRUE.equals(connector.getSmtpTls())) {
            // "required": refuse to send in clear text if the relay does not offer STARTTLS.
            properties.put("mail.smtp.starttls.enable", "true");
            properties.put("mail.smtp.starttls.required", "true");
        }
        if (connector.getUsername() != null && !connector.getUsername().isBlank()) {
            sender.setUsername(connector.getUsername());
            sender.setPassword(connector.getPasswordEncrypted());
            properties.put("mail.smtp.auth", "true");
        }
        return sender;
    }
}
