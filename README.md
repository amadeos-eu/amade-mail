# amade-mail

**amade-mail** is the Mailer of the [amadeOS](https://github.com/amadeos-eu/amadeos) desktop: an
IMAP/SMTP mail client in Java Swing, modelled on the CDE Mailer (`dtmail`) and extended with what a
mail client needs today: a folder column for IMAP, several accounts and safe display of HTML mail.

![License](https://img.shields.io/badge/license-EUPL--1.2-blue)
![Java](https://img.shields.io/badge/Java-25-orange)
![Debian](https://img.shields.io/badge/Debian-package-red)

> Status: early development. Reading, deleting, moving and sending work; see *Roadmap*.

---

## Window layout

```
┌ Mailer - Privat - INBOX ─────────────────────────────────────────────────┐
│ Mailbox  Message  Edit  Attachments  View  Compose  Move            Help │
├──────────────────┬───────────────────────────────────────────────────────┤
│ Folders          │     Sender        Subject            Date and time  │
│ All inboxes (5)  │ N   Alice         Front panel        08:12          │
│ ● Privat (3)     │ N@  Bob           Screenshot         07:55          │
│   Inbox (2)      │     root          Cron report        Mon Oct 12 23:00│
│   Drafts         ├───────────────────────────────────────────────────────┤
│   Sent           │ [Delete] [Next] [Previous] [Reply to Sender] [Forward]│
│   Trash          ├───────────────────────────────────────────────────────┤
│   ▾ Projekte     │ From: Bob <bob@example.org>                          │
│     amadeOS (1)  │ Subject: Screenshot                                  │
│ ● datazuul (2)   │ 2 remote image(s) blocked  [Load images] [Always …]  │
│ ● Vereine (offl.)│ Hi Ralf, …                                           │
│                  │ Attachments: [switcher.png (88k)]                     │
├──────────────────┴───────────────────────────────────────────────────────┤
│ Loaded 4 messages, 2 new                                                 │
└──────────────────────────────────────────────────────────────────────────┘
```

- **Folder column** (*View → Show Folders*): one node per account with its IMAP folder hierarchy and
  unread counts; special folders (Inbox, Drafts, Sent, Junk, Trash, Archive) first, detected via IMAP
  SPECIAL-USE or common names. With more than one account, *All inboxes* merges the inboxes.
- **Header list** with dtmail status letters: `N` new, `A` answered, `!` flagged, `@` attachment.
  In *All inboxes* a coloured dot shows the account.
- **Message view**: plain text or HTML (*View → Plain Text / HTML*), attachment bar with
  *Open* and *Save As…*, *Message → Show Source*.
- **Appointments in mail**: a message with the dtcm `** Calendar Appointment **` text or an `.ics`
  attachment shows a bar with *Schedule in Calendar*, which hands it to
  [amade-calendar](https://github.com/amadeos-eu/amade-calendar); files dropped on a compose window
  become attachments, so the Calendar's *Drag Appt* icon works as it did with the CDE Mailer.
- **Move menu** lists the folders of the selected message's account, as in dtmail.
- **Mail Options** (*Mailbox → Mail Options…*) is one dialog with a *Category* menu:
  - *Accounts*: list with Add / Remove / Move up / Move down. *Add…* opens an assistant: name and
    address, then the password and a connection test; Google mailboxes (also own domains whose MX
    points to Google) get a guided app password, and *Set up manually…* opens the full form:
    name, sender, IMAP and SMTP server
    (host, port, SSL/TLS or STARTTLS), user name, authentication (*Password* or *OAuth2 (Google)*),
    password, signature, colour; *Guess settings* from the address and *Test connection*.
  - *Message View*: plain text or HTML by default, remote images, check interval. When a check finds new messages in an inbox, a desktop notification says how many; a click on it shows the inbox.
- **Compose window**: From (account with colour), To, Cc, Bcc (*Format → Show Bcc Field*), Subject,
  attachments; *Reply to Sender*, *Reply to All*, *Forward*.
- **Address completion**: while you type in To, Cc or Bcc, a list offers the matching people and
  groups from the address books of [amade-contacts](https://github.com/amadeos-eu/amade-contacts)
  (any word of the name, the nickname or the address; "mull" finds "Müller"). Up and Down choose,
  Enter or Tab takes one; a group puts in all of its members.

## Security and privacy

- **HTML mail** is cleaned with [jsoup](https://jsoup.org/) (no scripts, frames, forms, event
  handlers or external style sheets) and rendered with
  [Flying Saucer](https://github.com/flyingsaucerproject/flyingsaucer) (XHTML + CSS 2.1, no JavaScript).
- **Remote images are blocked** by default (tracking pixels). A bar offers *Load images* once or
  *Always for this sender*. Allowed images are downloaded in the background; the renderer itself
  never opens network connections. Embedded images (`cid:`) are always shown.
- **Links** are never followed inside the mailer; a click shows the real target and asks before
  opening the web browser. `mailto:` links open a compose window.
- **Attachments** that could run a program (`.desktop`, `.sh`, `.jar`, ...) are not opened directly.
- **Passwords** are not stored in the configuration file but in the freedesktop Secret Service
  (gnome-keyring, KeePassXC) via `secret-tool` (Debian package `libsecret-tools`). Without a keyring,
  passwords are kept for the running session only.
- **OAuth2** (Gmail): no password is stored. You sign in once in the web browser (see
  [Gmail with OAuth2](#gmail-with-oauth2)); the refresh token is kept in the keyring, access tokens
  only in memory. IMAP and SMTP log in with SASL XOAUTH2 only.
- **TLS**: STARTTLS is *required* when selected (no silent fallback to plain text) and server
  certificates are checked against the host name.

## Configuration

`~/.config/amadeos/mail/` (or `$XDG_CONFIG_HOME/amadeos/mail/`), readable only by the user:

| File | Content |
|---|---|
| `accounts.conf` | accounts in display order, without passwords |
| `mail.conf` | Message View settings and check interval |
| `oauth2.conf` | OAuth client ID and secret per provider (`google.clientId`, `google.clientSecret`) |

### Gmail with OAuth2

Google lets the user grant access only in a real web browser, so the Mailer opens the system
browser once per account. The browser redirects back to a short-lived listener on `127.0.0.1`
(RFC 8252, with PKCE). After that the Mailer renews the access token in the background; you only
sign in again if Google revokes the refresh token, e.g. after a password change.

The Mailer needs an OAuth client of your own. To create it and add the account, follow
[CONTRIBUTING.md → Initial Setup - Google OAuth2](CONTRIBUTING.md#initial-setup---google-oauth2).

The simpler way for most people is a Gmail app password (see below), which needs no OAuth client;
the *Add account* assistant guides through it.

### Gmail with an app password

An app password is a 16-character password that Google generates for one application. It needs no
OAuth client and no browser sign-in, but your Google account must have 2-step verification.

1. Turn on 2-step verification: [Google Account → Security](https://myaccount.google.com/security)
   → *2-Step Verification* (*Bestätigung in zwei Schritten*).
2. Open [myaccount.google.com/apppasswords](https://myaccount.google.com/apppasswords), enter an app
   name such as `amade-mail`, and click **Create** (*Erstellen*).
3. Copy the 16-character password that Google shows. Google shows it only once.
4. In the Mailer, open *Mailbox → Mail Options… → Accounts → Add…*, enter your name and Gmail
   address and press *Next*. The assistant recognises the Google mailbox and shows these steps with
   buttons that open the two Google pages.
5. Paste the app password (spaces do not matter) and press *Connect*. The assistant tests IMAP
   (`imap.gmail.com` 993 SSL/TLS) and SMTP (`smtp.gmail.com` 465 SSL/TLS) with your full address as
   user name. Then *Done* and **OK**; the password is stored in the keyring.

Notes:

- If the app passwords page says the setting is not available, 2-step verification is off. Google
  also turns app passwords off for accounts with Advanced Protection, and Workspace admins can turn
  them off for their accounts.
- Google revokes all app passwords when you change your Google password. Create a new one and enter
  it when the Mailer asks.
- To revoke access, delete the app password on the same page.

## Languages

The Mailer speaks English, Deutsch, Français, Español and Italiano. It follows the language of the
amadeOS desktop; *Mailbox → Mail Options… → Language* sets an own language for the Mailer alone (from
the next start). Outside amadeOS it uses `LANG`. Dates in the message list and header, the reply
attribution ("On … wrote:") and the forward header are written the way the chosen language writes
them. The texts live in `src/main/resources/eu/amadeos/apps/mail/messages*.properties` (UTF-8);
a test checks that every translation is complete and that menu mnemonics stay unique.

## Architecture

Java 25, Swing, Guice; same structure as [amade-pad](https://github.com/amadeos-eu/amade-pad). Theme, Motif
look, start-up, keyring and XDG helpers come from
[amade-commons](https://github.com/amadeos-eu/amade-commons), so the Mailer follows the desktop theme
chosen in the Style Manager immediately, including *Dark Slate*.

| Package | Content |
|---|---|
| `domain` | `Account`, `AuthMethod`, `OAuth2Provider`, `OAuth2Client`, `ServerSettings`, `MailFolder`, `FolderRole`, `MessageSummary`, `MessageContent`, `OutgoingMessage`, `MailPreferences` |
| `repository` | `FileAccountRepository`, `PreferencesRepository`, `OAuth2ClientRepository` (passwords: `PasswordStore` from amade-commons) |
| `service` | `MailGateway` / `JakartaMailGateway` (IMAP + SMTP on Jakarta Mail / Eclipse Angus), `OAuth2Service` (browser sign-in, token refresh), `MessageParser`, `MessageComposer`, `HtmlSanitizer`, `RemoteImageLoader`, `ServerGuesser`, `MailtoLink` |
| `ui.main` | `MainWindow`, `MainMenuBar`, `MainPresenter` (all behaviour, testable without Swing windows) |
| `ui.folders`, `ui.messages`, `ui.view`, `ui.options`, `ui.compose` | folder column, header list, message view, Mail Options, compose window |

`JakartaMailGateway` keeps one IMAP connection per account. Operations on one account are
serialised, different accounts run in parallel on virtual threads, so a slow or unreachable server
never blocks the others; its node in the folder column shows *(offline)*. Results that arrive after
the user selected something else are dropped.

## Building and testing

Requirements: Java 25 JDK; `dpkg-deb` for the Debian package.

`amade-commons` is taken from JitPack. If it is checked out next to this repository
(`../amade-commons`), Gradle builds that checkout instead, so changes to both can be tested together.

```bash
./gradlew test                 # unit tests (presenter tests need a display or Xvfb)
./gradlew run                  # start the mailer
./gradlew run --args="mailto:someone@example.org?subject=Hello"
./gradlew deb                  # build/distributions/amade-mail_0.0.0~dev.0_all.deb
./gradlew installToAmadeOs     # copy the .deb into ../amadeos/config/packages.chroot/
```

The package installs `amade-mail.desktop` (`Categories=Network;Email;`, `x-scheme-handler/mailto`),
so the amadeOS front panel lists it in the Mail drawer.

## Roadmap

- [x] Accounts, keyring, IMAP folders, header list, plain and HTML view, attachments
- [x] Delete to Trash, Move, Mark as Unread, Compose / Reply / Forward with attachments, Sent copy
- [ ] IMAP IDLE for instant new-mail notification (and the full in-tray in the front panel)
- [ ] Autoconfig (Thunderbird ISPDB, DNS SRV per RFC 6186) in *Add account*
- [ ] Drag and drop of messages onto folders; folder management (new, rename, delete)
- [ ] Drafts, templates, aliases / several identities per account, vacation message
- [ ] Search; threading; printing
- [x] OAuth2 for Gmail
- [x] Appointments: *Schedule in Calendar* for dtcm text and `.ics` attachments, file drops on compose
- [ ] OAuth2 for Microsoft 365
- [ ] Offline cache of headers and messages

## License

amade-mail is free software, licensed under the
[European Union Public Licence v. 1.2](LICENSE) (EUPL-1.2, SPDX identifier `EUPL-1.2`), like amadeOS.

Copyright © 2026 datazuul.com and contributors.

Third-party libraries keep their licences: Jakarta Mail / Eclipse Angus (EPL-2.0 or GPL-2.0 with
Classpath Exception), jsoup (MIT), Flying Saucer (LGPL-2.1), Guice (Apache-2.0), SLF4J (MIT),
Logback (EPL-1.0 / LGPL-2.1).
