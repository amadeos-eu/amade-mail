package eu.amadeos.apps.mail.service;

import eu.amadeos.apps.mail.domain.AuthMethod;
import eu.amadeos.apps.mail.domain.ConnectionSecurity;
import eu.amadeos.apps.mail.domain.ServerSettings;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

/** MailtoLink, ServerGuesser and MailSessions. */
class SmallServicesTest {

    @Test
    void parsesMailtoLinks() {
        MailtoLink link = MailtoLink.parse("mailto:ralf@example.org?subject=Hello%20World&cc=a@b.c&body=1+1%3D2");
        assertEquals("ralf@example.org", link.to());
        assertEquals("a@b.c", link.cc());
        assertEquals("Hello World", link.subject());
        assertEquals("1+1=2", link.body());
        assertTrue(MailtoLink.isMailto(" MAILTO:x@y.z"));
        assertFalse(MailtoLink.isMailto("https://example.org"));
    }

    @Test
    void mailtoIgnoresUnknownHeaders() {
        MailtoLink link = MailtoLink.parse("mailto:?to=a@b.c&in-reply-to=%3Cx%3E&bcc=d@e.f");
        assertEquals("a@b.c", link.to());
        assertEquals("d@e.f", link.bcc());
    }

    @Test
    void guessesKnownProvidersAndConventions() {
        ServerGuesser guesser = new ServerGuesser();
        ServerGuesser.Guess gmx = guesser.guess("someone@GMX.de").orElseThrow();
        assertEquals("imap.gmx.net", gmx.imap().host());
        assertEquals("mail.gmx.net", gmx.smtp().host());
        assertEquals("someone@GMX.de", gmx.username());

        ServerGuesser.Guess other = guesser.guess("ralf@datazuul.com").orElseThrow();
        assertEquals(new ServerSettings("imap.datazuul.com", 993, ConnectionSecurity.TLS), other.imap());
        assertEquals(new ServerSettings("smtp.datazuul.com", 587, ConnectionSecurity.STARTTLS), other.smtp());

        assertEquals(AuthMethod.PASSWORD, other.auth());
        ServerGuesser.Guess gmail = guesser.guess("ralf@gmail.com").orElseThrow();
        // Google mailboxes use an app password; the browser sign-in needs a client verified by Google.
        assertEquals(AuthMethod.PASSWORD, gmail.auth());
        assertEquals("imap.gmail.com", gmail.imap().host());
        assertEquals(new ServerSettings("smtp.gmail.com", 465, ConnectionSecurity.TLS), gmail.smtp());
        assertEquals("ralf@gmail.com", gmail.username());

        assertTrue(guesser.guess("no-at-sign").isEmpty());
        assertTrue(guesser.guess("trailing@").isEmpty());
    }

    @Test
    void recognisesGoogleMailboxesAlsoOnOwnDomains() {
        java.util.List<String> asked = new java.util.ArrayList<>();
        ServerGuesser guesser = new ServerGuesser(domain -> {
            asked.add(domain);
            return switch (domain) {
                case "example-workspace.de" -> java.util.List.of("smtp.google.com");
                case "old-workspace.org" -> java.util.List.of("aspmx.l.google.com", "alt1.aspmx.l.google.com");
                case "broken.net" -> throw new IllegalStateException("no DNS");
                default -> java.util.List.of("mx.example.org");
            };
        });
        assertTrue(guesser.isGoogle("someone@GMAIL.com"));
        assertTrue(guesser.isGoogle("someone@googlemail.com"));
        assertTrue(guesser.isGoogle("anna@example-workspace.de"));
        assertTrue(guesser.isGoogle("anna@old-workspace.org"));
        assertFalse(guesser.isGoogle("anna@datazuul.com"));
        assertFalse(guesser.isGoogle("anna@broken.net"));
        assertFalse(guesser.isGoogle("anna@gmx.de"));
        assertFalse(guesser.isGoogle("no-at-sign"));
        // Known providers and Gmail need no DNS.
        assertEquals(java.util.List.of("example-workspace.de", "old-workspace.org", "datazuul.com", "broken.net"),
                asked);

        ServerGuesser.Guess workspace = guesser.guess("anna@example-workspace.de", true).orElseThrow();
        assertEquals("imap.gmail.com", workspace.imap().host());
        assertEquals("anna@example-workspace.de", workspace.username());
        assertEquals("imap.datazuul.com", guesser.guess("anna@datazuul.com", false).orElseThrow().imap().host());
    }

    @Test
    void googleLoginFailureSuggestsAnAppPassword() {
        ServerSettings gmail = new ServerSettings("imap.gmail.com", 993, ConnectionSecurity.TLS);
        MailServiceException google = JakartaMailGateway.failure("IMAP", gmail, AuthMethod.PASSWORD,
                new jakarta.mail.AuthenticationFailedException("[ALERT] Application-specific password required"));
        assertTrue(google.isAuthenticationFailure());
        assertTrue(google.getMessage().contains("myaccount.google.com/apppasswords"), google.getMessage());

        ServerSettings other = new ServerSettings("imap.example.org", 993, ConnectionSecurity.TLS);
        MailServiceException plain = JakartaMailGateway.failure("IMAP", other, AuthMethod.PASSWORD,
                new jakarta.mail.AuthenticationFailedException("Invalid credentials"));
        assertFalse(plain.getMessage().contains("apppasswords"));
    }

    @Test
    void readsTheHostOfAnMxRecord() {
        assertEquals("aspmx.l.google.com", ServerGuesser.mxHost("10 aspmx.l.google.com."));
        assertEquals("mx.example.org", ServerGuesser.mxHost(" 5   mx.example.org "));
    }

    @Test
    void imapsUsesImplicitTls() {
        ServerSettings server = new ServerSettings("imap.example.org", 993, ConnectionSecurity.TLS);
        Properties p = MailSessions.imapProperties(server);
        assertEquals("imaps", MailSessions.imapProtocol(server));
        assertEquals("imap.example.org", p.getProperty("mail.imaps.host"));
        assertEquals("993", p.getProperty("mail.imaps.port"));
        assertEquals("true", p.getProperty("mail.imaps.ssl.checkserveridentity"));
    }

    @Test
    void starttlsIsRequiredNotOptional() {
        ServerSettings server = new ServerSettings("smtp.example.org", 587, ConnectionSecurity.STARTTLS);
        Properties p = MailSessions.smtpProperties(server);
        assertEquals("smtp", MailSessions.smtpProtocol(server));
        assertEquals("true", p.getProperty("mail.smtp.starttls.enable"));
        assertEquals("true", p.getProperty("mail.smtp.starttls.required"));
        assertEquals("true", p.getProperty("mail.smtp.auth"));
    }

    @Test
    void oauth2UsesOnlyXoauth2() {
        ServerSettings imap = new ServerSettings("imap.gmail.com", 993, ConnectionSecurity.TLS);
        Properties p = MailSessions.imapProperties(imap, AuthMethod.OAUTH2_GOOGLE);
        assertEquals("XOAUTH2", p.getProperty("mail.imaps.auth.mechanisms"));
        assertEquals("true", p.getProperty("mail.imaps.auth.login.disable"));
        ServerSettings smtp = new ServerSettings("smtp.gmail.com", 465, ConnectionSecurity.TLS);
        Properties s = MailSessions.smtpProperties(smtp, AuthMethod.OAUTH2_GOOGLE);
        assertEquals("XOAUTH2", s.getProperty("mail.smtps.auth.mechanisms"));
        assertNull(MailSessions.smtpProperties(smtp).getProperty("mail.smtps.auth.mechanisms"));
    }
}
