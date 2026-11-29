package eu.amadeos.apps.mail.service;

import static eu.amadeos.commons.i18n.Texts.tr;

import eu.amadeos.apps.mail.domain.AuthMethod;
import eu.amadeos.apps.mail.domain.ConnectionSecurity;
import eu.amadeos.apps.mail.domain.ServerSettings;

import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;

/**
 * Suggests server settings from an e-mail address: a small table of well-known providers, otherwise
 * the common {@code imap.<domain>} / {@code smtp.<domain>} convention.
 *
 * <p>Mailboxes at Google (also on own domains whose mail goes to Google) log in with an app password:
 * Google no longer accepts the normal password, and its sign-in for apps needs a client registered and
 * verified by Google.
 *
 * <p>Next step: query an autoconfig database and DNS SRV records (RFC 6186).
 */
public final class ServerGuesser {
    /** Address domains of Google's free mail. */
    static final Set<String> GOOGLE_DOMAINS = Set.of("gmail.com", "googlemail.com");

    public record Guess(ServerSettings imap, ServerSettings smtp, String username, AuthMethod auth, String hint) {
    }

    private static final String GMAIL_HINT = tr("guess.google");
    private static final Guess GOOGLE = new Guess(new ServerSettings("imap.gmail.com", 993, ConnectionSecurity.TLS),
            new ServerSettings("smtp.gmail.com", 465, ConnectionSecurity.TLS), "", AuthMethod.PASSWORD, GMAIL_HINT);

    private static final Map<String, Guess> PROVIDERS = Map.ofEntries(
            Map.entry("gmail.com", GOOGLE),
            Map.entry("googlemail.com", GOOGLE),
            provider("gmx.de", "imap.gmx.net", 993, ConnectionSecurity.TLS, "mail.gmx.net", 587,
                    ConnectionSecurity.STARTTLS, tr("guess.enable-imap", "GMX")),
            provider("gmx.net", "imap.gmx.net", 993, ConnectionSecurity.TLS, "mail.gmx.net", 587,
                    ConnectionSecurity.STARTTLS, tr("guess.enable-imap", "GMX")),
            provider("web.de", "imap.web.de", 993, ConnectionSecurity.TLS, "smtp.web.de", 587,
                    ConnectionSecurity.STARTTLS, tr("guess.enable-imap", "WEB.DE")),
            provider("t-online.de", "secureimap.t-online.de", 993, ConnectionSecurity.TLS, "securesmtp.t-online.de",
                    465, ConnectionSecurity.TLS, tr("guess.telekom")),
            provider("posteo.de", "posteo.de", 993, ConnectionSecurity.TLS, "posteo.de", 587,
                    ConnectionSecurity.STARTTLS, ""),
            provider("mailbox.org", "imap.mailbox.org", 993, ConnectionSecurity.TLS, "smtp.mailbox.org", 465,
                    ConnectionSecurity.TLS, ""),
            provider("icloud.com", "imap.mail.me.com", 993, ConnectionSecurity.TLS, "smtp.mail.me.com", 587,
                    ConnectionSecurity.STARTTLS, tr("guess.icloud")));

    private final Function<String, List<String>> mx;

    public ServerGuesser() {
        this(ServerGuesser::lookupMx);
    }

    /** @param mx the mail exchangers of a domain; may throw, which counts as "none" */
    ServerGuesser(Function<String, List<String>> mx) {
        this.mx = mx;
    }

    /** The part after the {@code @}, in lower case; empty if the address is incomplete. */
    public static Optional<String> domain(String email) {
        if (email == null) return Optional.empty();
        String address = email.strip().toLowerCase(Locale.ROOT);
        int at = address.lastIndexOf('@');
        if (at <= 0 || at == address.length() - 1) return Optional.empty();
        return Optional.of(address.substring(at + 1));
    }

    /**
     * Whether the mailbox is at Google: a Gmail address, or an own domain whose mail exchangers are
     * Google's (Google Workspace). Asks the DNS, so it may block for a few seconds; not on the EDT.
     */
    public boolean isGoogle(String email) {
        Optional<String> domain = domain(email);
        if (domain.isEmpty()) return false;
        if (GOOGLE_DOMAINS.contains(domain.get())) return true;
        if (PROVIDERS.containsKey(domain.get())) return false;
        try {
            return mx.apply(domain.get()).stream()
                    .map(host -> host.toLowerCase(Locale.ROOT))
                    .anyMatch(host -> host.endsWith(".google.com") || host.equals("google.com")
                            || host.endsWith(".googlemail.com"));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Like {@link #guess(String)}, but with Google's servers for a mailbox known to be at Google. */
    public Optional<Guess> guess(String email, boolean google) {
        if (!google || domain(email).isEmpty()) return guess(email);
        return Optional.of(new Guess(GOOGLE.imap(), GOOGLE.smtp(), email.strip(), GOOGLE.auth(), GOOGLE.hint()));
    }

    public Optional<Guess> guess(String email) {
        Optional<String> found = domain(email);
        if (found.isEmpty()) return Optional.empty();
        String domain = found.get();
        Guess known = PROVIDERS.get(domain);
        if (known != null) {
            return Optional.of(new Guess(known.imap(), known.smtp(), email.strip(), known.auth(), known.hint()));
        }
        return Optional.of(new Guess(
                new ServerSettings("imap." + domain, 993, ConnectionSecurity.TLS),
                new ServerSettings("smtp." + domain, 587, ConnectionSecurity.STARTTLS),
                email.strip(),
                AuthMethod.PASSWORD,
                tr("guess.from-domain")));
    }

    private static Map.Entry<String, Guess> provider(String domain, String imapHost, int imapPort,
                                                     ConnectionSecurity imapSecurity, String smtpHost, int smtpPort,
                                                     ConnectionSecurity smtpSecurity, String hint) {
        return Map.entry(domain, new Guess(new ServerSettings(imapHost, imapPort, imapSecurity),
                new ServerSettings(smtpHost, smtpPort, smtpSecurity), "", AuthMethod.PASSWORD, hint));
    }

    /** Host names of the mail exchangers of the domain, from the DNS. */
    static List<String> lookupMx(String domain) {
        Hashtable<String, String> env = new Hashtable<>();
        env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
        env.put("com.sun.jndi.dns.timeout.initial", "2000");
        env.put("com.sun.jndi.dns.timeout.retries", "1");
        List<String> hosts = new ArrayList<>();
        try {
            DirContext dns = new InitialDirContext(env);
            try {
                Attribute records = dns.getAttributes(domain, new String[]{"MX"}).get("MX");
                if (records == null) return hosts;
                NamingEnumeration<?> values = records.getAll();
                while (values.hasMore()) hosts.add(mxHost(String.valueOf(values.next())));
            } finally {
                dns.close();
            }
        } catch (NamingException e) {
            throw new IllegalStateException("MX lookup failed for " + domain, e);
        }
        return hosts;
    }

    /** "10 aspmx.l.google.com." → "aspmx.l.google.com" */
    static String mxHost(String record) {
        String[] parts = record.strip().split("\\s+");
        String host = parts[parts.length - 1];
        return host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
    }
}
