package com.irvinsegura.routeplanner.notifications.infrastructure.email;

import com.irvinsegura.routeplanner.notifications.domain.model.Messages.EmailMessage;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.EmailSender;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.SendFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

/**
 * Email with a plain-text and an HTML version through the platform's SMTP server, sent from its address with the organization's name, and
 * replies going where the organization says.
 */
public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mail;
    private final String from;
    private final Set<String> trustedOrigins;

    /**
     * @param trustedOrigins the platform's own sites: only links to them become a button or a link in the HTML
     */
    public SmtpEmailSender(JavaMailSender mail, String from, Set<String> trustedOrigins) {
        this.mail = mail;
        this.from = from;
        this.trustedOrigins = Set.copyOf(trustedOrigins);
    }

    /** {@code https://host[:port]} of a site, as the trusted origins are given. */
    public static String originOf(String url) {
        return EmailLayout.origin(url);
    }

    @Override
    public void send(EmailMessage message) {
        MimeMessage mime = mail.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(mime, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from, message.senderName());
            helper.setTo(message.to());
            if (message.replyTo() != null) {
                helper.setReplyTo(message.replyTo());
            }
            helper.setSubject(message.subject());
            // Both versions: clients that cannot show HTML (or readers who turned it off) get the plain text
            helper.setText(message.body(), EmailLayout.html(message.senderName(), message.subject(), message.body(),
                    trustedOrigins));
        } catch (MessagingException | UnsupportedEncodingException e) {
            throw new SendFailedException("The email could not be written: " + e.getMessage(), false, e);
        }
        try {
            mail.send(mime);
        } catch (MailParseException | MailPreparationException e) {
            throw new SendFailedException("The email could not be written: " + e.getMessage(), false, e);
        } catch (MailAuthenticationException e) {
            // The platform's credentials, not the customer's address: may work once an operator fixes them
            throw new SendFailedException("The mail server refused the platform's credentials", true, e);
        } catch (MailException e) {
            throw new SendFailedException("The mail server did not take the email: " + e.getMessage(), true, e);
        }
    }
}
