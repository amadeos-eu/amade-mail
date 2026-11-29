package eu.amadeos.apps.mail.ui.options;

import static eu.amadeos.commons.i18n.Texts.tr;

import eu.amadeos.apps.mail.domain.Account;
import eu.amadeos.apps.mail.domain.AccountColor;
import eu.amadeos.apps.mail.service.ServerGuesser;
import eu.amadeos.commons.swing.AmadeUI;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/**
 * "Add account" assistant: name and address, then the password, then a connection test. Known
 * providers need nothing else. Mailboxes at Google get a guided app password: Google no longer accepts
 * the normal password from mail programs.
 *
 * <p>Pages: address → password (Google: app password steps) → done. "Set up manually" returns the
 * entered address so the caller can show the full form.
 */
final class AccountAssistant {

    /**
     * @param account  the new account
     * @param password the tested password, or null after "Set up manually" without one
     * @param manual   the user wants to enter the servers in the full form
     */
    record Result(Account account, String password, boolean manual) {
    }

    // --8<-- [start:google-links]
    /** Google's page to switch on 2-Step Verification, which app passwords need. */
    static final String GOOGLE_TWO_STEP = "https://myaccount.google.com/signinoptions/twosv";
    /** Google's page to create an app password. */
    static final String GOOGLE_APP_PASSWORDS = "https://myaccount.google.com/apppasswords";
    // --8<-- [end:google-links]

    private static final String ADDRESS = "address";
    private static final String PASSWORD = "password";
    private static final String DONE = "done";

    private final ServerGuesser guesser;
    private final AccountsPanel.ConnectionTester tester;
    private final Consumer<String> browser;
    private final AccountColor color;
    private final JDialog dialog;
    private final CardLayout cards = new CardLayout();
    private final JPanel pages = new JPanel(cards);

    private final JTextField displayName = new JTextField(26);
    private final JTextField email = new JTextField(26);
    private final JLabel addressStatus = status();
    private final JButton next = new JButton(tr("assistant.next"));

    private final JPanel passwordPage = page();
    private final JPasswordField password = new JPasswordField(22);
    private final JLabel passwordStatus = status();
    private final JButton connect = new JButton(tr("assistant.connect"));

    private final JLabel doneAddress = new JLabel();
    private final JLabel doneMessage = new JLabel();
    private final JTextField accountName = new JTextField(22);
    private final JComboBox<AccountColor> accountColor = new JComboBox<>(AccountColor.values());
    private final JButton finish = new JButton(tr("assistant.finish"));

    private ServerGuesser.Guess guess;
    private boolean google;
    private Account tested;
    private String testedPassword;
    private Result result;
    /** Increased on "Back", so a late test answer for the old page is ignored. */
    private int generation;

    AccountAssistant(Window owner, ServerGuesser guesser, AccountsPanel.ConnectionTester tester,
                     Consumer<String> browser, AccountColor color) {
        this.guesser = guesser;
        this.tester = tester;
        this.browser = browser;
        this.color = color;
        dialog = new JDialog(owner, tr("assistant.title"), Dialog.ModalityType.APPLICATION_MODAL);
        pages.add(addressPage(), ADDRESS);
        connect.addActionListener(e -> testConnection());
        pages.add(withButtons(passwordPage, button(tr("assistant.manual"), this::manual),
                button(tr("assistant.back"), () -> {
                    generation++;
                    show(ADDRESS);
                }), connect), PASSWORD);
        pages.add(donePage(), DONE);
        dialog.setContentPane(pages);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        show(ADDRESS);
    }

    /** Shows the assistant; null if the user cancelled. */
    Result ask() {
        dialog.pack();
        dialog.setMinimumSize(dialog.getSize());
        dialog.setLocationRelativeTo(dialog.getOwner());
        dialog.setVisible(true);
        return result;
    }

    // ---- page 1: address ------------------------------------------------------------------------------

    private JComponent addressPage() {
        JPanel p = page();
        p.add(heading(tr("assistant.address.heading")));
        p.add(Box.createVerticalStrut(4));
        p.add(note(tr("assistant.address.intro")));
        p.add(Box.createVerticalStrut(14));
        p.add(form(new String[]{tr("accounts.display-name"), tr("accounts.email")},
                new JComponent[]{displayName, email}));
        p.add(Box.createVerticalStrut(10));
        p.add(addressStatus);
        p.add(Box.createVerticalGlue());
        next.addActionListener(e -> lookUp());
        return withButtons(p, button(tr("assistant.manual"), this::manual),
                button(tr("assistant.cancel"), dialog::dispose), next);
    }

    /** Finds the servers; asks the DNS whether the mail of an own domain goes to Google. */
    private void lookUp() {
        String address = email.getText().strip();
        if (ServerGuesser.domain(address).isEmpty()) {
            addressStatus.setText(tr("accounts.hint.complete-address"));
            return;
        }
        next.setEnabled(false);
        addressStatus.setText(tr("assistant.address.looking"));
        new SwingWorker<Boolean, Void>() {
            @Override
            protected Boolean doInBackground() {
                return guesser.isGoogle(address);
            }

            @Override
            protected void done() {
                next.setEnabled(true);
                addressStatus.setText(" ");
                try {
                    google = get();
                } catch (InterruptedException | ExecutionException e) {
                    google = false;
                }
                guess = guesser.guess(address, google).orElseThrow();
                buildPasswordPage(address);
                show(PASSWORD);
            }
        }.execute();
    }

    // ---- page 2: password ------------------------------------------------------------------------------

    private void buildPasswordPage(String address) {
        passwordPage.removeAll();
        password.setText("");
        passwordStatus.setText(" ");
        if (google) {
            passwordPage.add(heading(tr("assistant.google.heading")));
            passwordPage.add(Box.createVerticalStrut(4));
            passwordPage.add(note(tr("assistant.google.intro", address)));
            passwordPage.add(Box.createVerticalStrut(14));
            String account = "?authuser=" + URLEncoder.encode(address, StandardCharsets.UTF_8);
            passwordPage.add(step(1, tr("assistant.google.step1"), button(tr("assistant.google.step1.button"),
                    () -> browser.accept(GOOGLE_TWO_STEP + account))));
            passwordPage.add(Box.createVerticalStrut(10));
            passwordPage.add(step(2, tr("assistant.google.step2"), button(tr("assistant.google.step2.button"),
                    () -> browser.accept(GOOGLE_APP_PASSWORDS + account))));
            passwordPage.add(Box.createVerticalStrut(10));
            passwordPage.add(step(3, tr("assistant.google.step3"), password));
            passwordPage.add(Box.createVerticalStrut(10));
            passwordPage.add(note(tr("assistant.google.managed")));
        } else {
            passwordPage.add(heading(tr("assistant.password.heading")));
            passwordPage.add(Box.createVerticalStrut(4));
            passwordPage.add(note(tr("assistant.password.intro", address, guess.imap().host(), guess.smtp().host())));
            passwordPage.add(Box.createVerticalStrut(14));
            passwordPage.add(form(new String[]{tr("accounts.password")}, new JComponent[]{password}));
            if (!guess.hint().isBlank()) {
                passwordPage.add(Box.createVerticalStrut(8));
                passwordPage.add(note(guess.hint()));
            }
        }
        passwordPage.add(Box.createVerticalStrut(10));
        passwordPage.add(passwordStatus);
        passwordPage.add(Box.createVerticalGlue());
        connect.setEnabled(true);
        passwordPage.revalidate();
        dialog.pack();
        dialog.setMinimumSize(null);
        dialog.setMinimumSize(dialog.getSize());
    }

    private void testConnection() {
        String typed = new String(password.getPassword());
        // Google shows app passwords in groups of four ("abcd efgh ijkl mnop").
        String secret = google ? typed.replaceAll("\\s+", "") : typed;
        if (secret.isEmpty()) {
            passwordStatus.setText(tr("test.no-password"));
            return;
        }
        Account account = account(defaultName());
        connect.setEnabled(false);
        passwordStatus.setText(tr("accounts.testing", account.imap().host(), account.smtp().host()));
        int asked = ++generation;
        tester.test(account, secret, ok -> {
            if (asked != generation) return;
            tested = account;
            testedPassword = secret;
            doneAddress.setText(account.email());
            doneMessage.setText("<html><div style='width:360px'>" + ok + "</div></html>");
            accountName.setText(account.name());
            accountColor.setSelectedItem(account.color());
            show(DONE);
        }, failed -> {
            if (asked != generation) return;
            connect.setEnabled(true);
            passwordStatus.setText("<html><div style='width:400px'>" + failed + "</div></html>");
            dialog.pack();
        });
    }

    // ---- page 3: done ------------------------------------------------------------------------------------

    private JComponent donePage() {
        JPanel p = page();
        JPanel top = new JPanel(new BorderLayout(12, 0));
        top.setOpaque(false);
        JLabel check = new JLabel("\u2714");
        check.setFont(check.getFont().deriveFont(Font.BOLD, check.getFont().getSize2D() * 2.2f));
        check.setForeground(AmadeUI.theme().activeTitleBg());
        top.add(check, BorderLayout.WEST);
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(heading(tr("assistant.done.heading")));
        text.add(doneAddress);
        top.add(text, BorderLayout.CENTER);
        top.setAlignmentX(0);
        top.setMaximumSize(new Dimension(Integer.MAX_VALUE, top.getPreferredSize().height));
        p.add(top);
        p.add(Box.createVerticalStrut(12));
        doneMessage.setAlignmentX(0);
        p.add(doneMessage);
        p.add(Box.createVerticalStrut(14));
        p.add(form(new String[]{tr("accounts.name"), tr("accounts.color")},
                new JComponent[]{accountName, accountColor}));
        p.add(Box.createVerticalGlue());
        finish.addActionListener(e -> {
            Account a = tested;
            result = new Result(new Account(a.id(), accountName.getText(), a.displayName(), a.email(), a.username(),
                    a.imap(), a.smtp(), a.signature(), (AccountColor) accountColor.getSelectedItem(), a.auth()),
                    testedPassword, false);
            dialog.dispose();
        });
        return withButtons(p, null, finish);
    }

    // ---- results --------------------------------------------------------------------------------------

    /** Closes the assistant and hands the address to the full form. */
    private void manual() {
        String address = email.getText().strip();
        ServerGuesser.Guess g = guess != null ? guess : guesser.guess(address).orElse(null);
        Account blank = Account.blank(color);
        if (g == null) {
            result = new Result(new Account(blank.id(), blank.name(), displayName.getText(), address, address,
                    blank.imap(), blank.smtp(), "", color, blank.auth()), null, true);
        } else {
            guess = g;
            String typed = new String(password.getPassword());
            String secret = google ? typed.replaceAll("\\s+", "") : typed;
            result = new Result(account(defaultName()), secret.isEmpty() ? null : secret, true);
        }
        dialog.dispose();
    }

    private Account account(String name) {
        String address = email.getText().strip();
        return new Account(Account.newId(), name, displayName.getText(), address, guess.username(), guess.imap(),
                guess.smtp(), "", color, guess.auth());
    }

    /** "Gmail" for Google's free mail, otherwise the domain. */
    private String defaultName() {
        String domain = ServerGuesser.domain(email.getText()).orElse("");
        return domain.equals("gmail.com") || domain.equals("googlemail.com") ? "Gmail" : domain;
    }

    // ---- building blocks --------------------------------------------------------------------------------

    private void show(String page) {
        cards.show(pages, page);
        JButton defaultButton = switch (page) {
            case ADDRESS -> next;
            case PASSWORD -> connect;
            default -> finish;
        };
        dialog.getRootPane().setDefaultButton(defaultButton);
        SwingUtilities.invokeLater(() -> {
            switch (page) {
                case ADDRESS -> (displayName.getText().isBlank() ? displayName : email).requestFocusInWindow();
                case PASSWORD -> password.requestFocusInWindow();
                default -> finish.requestFocusInWindow();
            }
        });
    }

    private static JPanel page() {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(new EmptyBorder(18, 22, 8, 22));
        return p;
    }

    /** @param left shown at the left edge, e.g. "Set up manually"; may be null */
    private static JPanel withButtons(JPanel content, JButton left, JButton... buttons) {
        JPanel w = new JPanel(new BorderLayout());
        w.add(content, BorderLayout.CENTER);
        JPanel bar = new JPanel(new BorderLayout());
        bar.setOpaque(false);
        bar.setBorder(new EmptyBorder(6, 16, 14, 16));
        JPanel b = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        b.setOpaque(false);
        for (JButton button : buttons) b.add(button);
        if (left != null) bar.add(left, BorderLayout.WEST);
        bar.add(b, BorderLayout.EAST);
        w.add(bar, BorderLayout.SOUTH);
        return w;
    }

    private static JLabel heading(String text) {
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(Font.BOLD, l.getFont().getSize2D() * 1.25f));
        l.setAlignmentX(0);
        return l;
    }

    private static JLabel note(String text) {
        JLabel l = new JLabel("<html><div style='width:400px'>" + text + "</div></html>");
        l.setAlignmentX(0);
        return l;
    }

    private static JLabel status() {
        JLabel l = new JLabel(" ");
        l.setAlignmentX(0);
        return l;
    }

    private static JComponent form(String[] labels, JComponent[] fields) {
        JPanel f = new JPanel(new GridBagLayout());
        f.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 0, 3, 10);
        for (int i = 0; i < labels.length; i++) {
            c.gridx = 0;
            c.gridy = i;
            c.anchor = GridBagConstraints.LINE_END;
            c.fill = GridBagConstraints.NONE;
            c.weightx = 0;
            JLabel label = new JLabel(labels[i]);
            label.setLabelFor(fields[i]);
            f.add(label, c);
            c.gridx = 1;
            c.anchor = GridBagConstraints.LINE_START;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.weightx = 1;
            f.add(fields[i], c);
        }
        f.setAlignmentX(0);
        f.setMaximumSize(new Dimension(Integer.MAX_VALUE, f.getPreferredSize().height));
        return f;
    }

    /** A numbered step: bold title, then the button or field that does it. */
    private static JComponent step(int number, String html, JComponent action) {
        JPanel r = new JPanel(new BorderLayout(10, 4));
        r.setOpaque(false);
        JLabel n = new JLabel(number + ".");
        n.setFont(n.getFont().deriveFont(Font.BOLD));
        n.setVerticalAlignment(SwingConstants.TOP);
        r.add(n, BorderLayout.WEST);
        JPanel body = new JPanel(new BorderLayout(0, 6));
        body.setOpaque(false);
        body.add(new JLabel("<html><div style='width:360px'>" + html + "</div></html>"), BorderLayout.NORTH);
        JPanel holder = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        holder.setOpaque(false);
        holder.add(action);
        body.add(holder, BorderLayout.CENTER);
        r.add(body, BorderLayout.CENTER);
        r.setAlignmentX(0);
        r.setMaximumSize(new Dimension(Integer.MAX_VALUE, r.getPreferredSize().height));
        return r;
    }

    private static JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.addActionListener(e -> action.run());
        return b;
    }
}
