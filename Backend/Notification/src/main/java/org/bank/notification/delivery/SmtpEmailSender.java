package org.bank.notification.delivery;

import lombok.extern.slf4j.Slf4j;
import org.bank.common.dto.enums.NotificationChannel;
import org.bank.notification.config.NotificationProperties;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** Plain-text email over SMTP (MailHog in development). */
@Slf4j
@Component
public class SmtpEmailSender implements NotificationChannelSender {

    private final JavaMailSender mailSender;
    private final String fromAddress;

    public SmtpEmailSender(JavaMailSender mailSender, NotificationProperties properties) {
        this.mailSender = mailSender;
        this.fromAddress = properties.fromAddress();
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.EMAIL;
    }

    @Override
    public String provider() {
        return "smtp";
    }

    @Override
    public void send(OutboundMessage message) {
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(fromAddress);
        mail.setTo(message.recipient());
        mail.setSubject(message.subject());
        mail.setText(message.body());
        try {
            mailSender.send(mail);
        } catch (MailParseException | MailPreparationException ex) {
            // The message itself is wrong; sending it again cannot succeed.
            throw new DeliveryException("Message rejected: " + ex.getClass().getSimpleName(), false, ex);
        } catch (MailException ex) {
            throw new DeliveryException("SMTP delivery failed: " + ex.getClass().getSimpleName(), true, ex);
        }
    }
}
