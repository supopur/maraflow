package cz.maramat.classroom;

import cz.maramat.io.MflProjectSerializer;
import cz.maramat.model.AuditEntry;
import cz.maramat.model.Project;
import cz.maramat.settings.AppSettings;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

/**
 * The separate program that sets a PC up for classroom mode: the teacher creates the classroom on
 * their PC, then the same tool joins each student workstation with the classroom code and the
 * passphrase. Started with {@code --classroom-setup}; with more arguments it runs without a window,
 * for deploying to many PCs at once:
 *
 * <pre>
 * --classroom-setup --status
 * --classroom-setup --join CODE      passphrase in the MARAFLOW_CLASSROOM_PASS environment variable
 * --classroom-setup --leave          same passphrase variable
 * </pre>
 */
public final class ClassroomSetupTool {

    private static final String PASS_ENV = "MARAFLOW_CLASSROOM_PASS";
    private static final int MIN_PASSPHRASE = 12;

    private final JFrame frame = new JFrame("MaraFlow Classroom Setup"
            + (System.getProperty("maraflow.titleSuffix", "").isEmpty() ? "" : "   [" + System.getProperty("maraflow.titleSuffix") + "]"));
    private final JLabel statusLabel = new JLabel();
    private final JLabel machineLabel = new JLabel();
    private final JButton createBtn = new JButton("Create a classroom on this PC (teacher)...");
    private final JButton joinStationBtn = new JButton("Join a classroom as a student workstation...");
    private final JButton joinTeacherBtn = new JButton("Join a classroom as another teacher PC...");
    private final JButton codeBtn = new JButton("Show the classroom code");
    private final JButton inspectBtn = new JButton("Inspect a protected project...");
    private final JButton leaveBtn = new JButton("Remove this PC from the classroom...");

    public static void main(String[] args) {
        if (args.length > 0) {
            System.exit(runCommandLine(args));
        }
        AppSettings.get().applyLookAndFeel();
        SwingUtilities.invokeLater(() -> new ClassroomSetupTool().show());
    }

    // ------------------------------------------------------------------ command line

    static int runCommandLine(String[] args) {
        Classroom c = Classroom.current();
        try {
            switch (args[0]) {
                case "--status" -> {
                    System.out.println(describe(c));
                    return 0;
                }
                case "--join" -> {
                    if (args.length < 2) return usage();
                    char[] pass = passFromEnv();
                    if (pass == null) return 2;
                    if (c.isEnrolled() && !c.checkPassphrase(pass)) {
                        System.err.println("This PC is already in another classroom; remove it with that classroom's passphrase first.");
                        return 1;
                    }
                    c.join(args[1], pass, Classroom.Role.STATION, args.length > 2 ? args[2] : "");
                    System.out.println(describe(c));
                    return 0;
                }
                case "--leave" -> {
                    char[] pass = passFromEnv();
                    if (pass == null) return 2;
                    if (!c.checkPassphrase(pass)) {
                        System.err.println("Wrong passphrase.");
                        return 1;
                    }
                    c.leave();
                    System.out.println(describe(c));
                    return 0;
                }
                default -> {
                    return usage();
                }
            }
        } catch (Exception e) {
            System.err.println(e.getMessage());
            return 1;
        }
    }

    private static char[] passFromEnv() {
        String p = System.getenv(PASS_ENV);
        if (p == null || p.isEmpty()) {
            System.err.println("Set the classroom passphrase in the " + PASS_ENV + " environment variable.");
            return null;
        }
        return p.toCharArray();
    }

    private static int usage() {
        System.err.println("Usage: --classroom-setup [--status | --join CODE [LABEL] | --leave]");
        return 2;
    }

    private static String describe(Classroom c) {
        String label = c.label().isEmpty() ? "" : " \"" + c.label() + "\"";
        return switch (c.role()) {
            case NONE -> "This PC is not in a classroom.";
            case STATION -> "Student workstation of classroom" + label + ".";
            case TEACHER -> "Teacher PC of classroom" + label + ".";
        };
    }

    // ------------------------------------------------------------------ window

    private void show() {
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        JPanel status = new JPanel(new GridLayout(0, 1, 0, 4));
        statusLabel.setFont(statusLabel.getFont().deriveFont(statusLabel.getFont().getSize2D() + 2f));
        status.add(statusLabel);
        status.add(machineLabel);
        root.add(status, BorderLayout.NORTH);

        JPanel buttons = new JPanel();
        buttons.setLayout(new BoxLayout(buttons, BoxLayout.Y_AXIS));
        for (JButton b : List.of(createBtn, joinStationBtn, joinTeacherBtn, codeBtn, inspectBtn, leaveBtn)) {
            b.setAlignmentX(Component.LEFT_ALIGNMENT);
            b.setMaximumSize(new Dimension(Integer.MAX_VALUE, b.getPreferredSize().height));
            buttons.add(b);
            buttons.add(Box.createVerticalStrut(6));
        }
        root.add(buttons, BorderLayout.CENTER);

        createBtn.addActionListener(e -> onCreate());
        joinStationBtn.addActionListener(e -> onJoin(Classroom.Role.STATION));
        joinTeacherBtn.addActionListener(e -> onJoin(Classroom.Role.TEACHER));
        codeBtn.addActionListener(e -> showCode());
        inspectBtn.addActionListener(e -> onInspect());
        leaveBtn.addActionListener(e -> onLeave());

        frame.setContentPane(root);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        refresh();
        frame.pack();
        frame.setMinimumSize(new Dimension(460, frame.getHeight()));
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    private void refresh() {
        Classroom c = Classroom.current();
        statusLabel.setText(describe(c));
        String id = c.machineId();
        machineLabel.setText(id == null ? "This computer reports no machine ID; classroom mode is unavailable."
                : "Workstation ID: " + id.substring(0, 8));
        boolean enrolled = c.isEnrolled();
        createBtn.setEnabled(id != null);
        joinStationBtn.setEnabled(id != null);
        joinTeacherBtn.setEnabled(id != null);
        codeBtn.setEnabled(c.isTeacher());
        inspectBtn.setEnabled(enrolled);
        leaveBtn.setEnabled(enrolled);
    }

    /** A PC already in a classroom changes only with that classroom's passphrase. */
    private boolean confirmCurrentClassroom(String action) {
        Classroom c = Classroom.current();
        if (!c.isEnrolled()) return true;
        JPasswordField pass = new JPasswordField(24);
        int r = JOptionPane.showConfirmDialog(frame, new Object[]{
                "This PC is in a classroom. To " + action + ", enter that classroom's passphrase:", pass},
                "Current classroom", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return false;
        boolean ok = busy(() -> c.checkPassphrase(pass.getPassword()));
        if (!ok) JOptionPane.showMessageDialog(frame, "Wrong passphrase.", "Current classroom", JOptionPane.ERROR_MESSAGE);
        return ok;
    }

    private void onCreate() {
        if (!confirmCurrentClassroom("create a new one")) return;
        JTextField name = new JTextField(24);
        JPasswordField pass = new JPasswordField(24);
        JPasswordField again = new JPasswordField(24);
        int r = JOptionPane.showConfirmDialog(frame, new Object[]{
                "Classroom name (e.g. Room 214, 2026/27):", name,
                "Passphrase (at least " + MIN_PASSPHRASE + " characters; a few random words work well):", pass,
                "Passphrase again:", again},
                "Create a classroom", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        char[] p = pass.getPassword();
        if (p.length < MIN_PASSPHRASE) {
            error("The passphrase needs at least " + MIN_PASSPHRASE + " characters.");
            return;
        }
        if (!Arrays.equals(p, again.getPassword())) {
            error("The two passphrases differ.");
            return;
        }
        try {
            busyIo(() -> Classroom.current().createClassroom(name.getText(), p));
        } catch (Exception ex) {
            error(ex.getMessage());
            return;
        }
        refresh();
        showCode();
    }

    private void onJoin(Classroom.Role role) {
        if (!confirmCurrentClassroom("join another")) return;
        JTextField code = new JTextField(24);
        JTextField name = new JTextField(24);
        JPasswordField pass = new JPasswordField(24);
        int r = JOptionPane.showConfirmDialog(frame, new Object[]{
                "Classroom code (shown on the teacher PC):", code,
                "Classroom passphrase:", pass,
                "Classroom name (optional, for display):", name},
                role == Classroom.Role.TEACHER ? "Join as a teacher PC" : "Join as a student workstation",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        try {
            busyIo(() -> Classroom.current().join(code.getText(), pass.getPassword(), role, name.getText()));
        } catch (Exception ex) {
            error(ex.getMessage());
            return;
        }
        refresh();
        JOptionPane.showMessageDialog(frame, describe(Classroom.current()), "Joined", JOptionPane.INFORMATION_MESSAGE);
    }

    private void showCode() {
        JTextField code = new JTextField(Classroom.current().classroomCode());
        code.setEditable(false);
        JOptionPane.showMessageDialog(frame, new Object[]{
                "Classroom code. Type it, with the passphrase, at each student workstation:", code},
                "Classroom code", JOptionPane.INFORMATION_MESSAGE);
    }

    private void onInspect() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("Maraflow Project (*.mfl)", "mfl"));
        if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        Project p;
        try {
            p = MflProjectSerializer.loadProject(f);
        } catch (Exception ex) {
            error(ex.getMessage());
            return;
        }
        if (!p.isProtectedProject()) {
            JOptionPane.showMessageDialog(frame, f.getName() + " is a normal (unprotected) project.",
                    "Inspect", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<AuditEntry> trail = p.getAuditTrail();
        trail = trail.subList(0, Math.max(0, trail.size() - 1)); // drop our own "opened" entry
        DefaultTableModel model = new DefaultTableModel(new Object[]{"Time", "Event", "User", "Workstation"}, 0);
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        for (AuditEntry e : trail) {
            model.addRow(new Object[]{fmt.format(new Date(e.timeMillis())), e.event(), e.user(), e.machine()});
        }
        JTable table = new JTable(model);
        table.setEnabled(false);
        JScrollPane sp = new JScrollPane(table);
        sp.setPreferredSize(new Dimension(620, 300));
        String owner = p.getProtectedOwnerMachine();
        String ownerText = "Belongs to workstation " + (owner == null ? Classroom.current().machineId() : owner).substring(0, 8)
                + (owner == null ? " (this PC)" : "");
        JOptionPane.showMessageDialog(frame, new Object[]{f.getName(), ownerText, sp},
                "Protected project history", JOptionPane.PLAIN_MESSAGE);
    }

    private void onLeave() {
        if (!confirmCurrentClassroom("remove it")) return;
        try {
            Classroom.current().leave();
        } catch (Exception ex) {
            error(ex.getMessage());
            return;
        }
        refresh();
    }

    private void error(String msg) {
        JOptionPane.showMessageDialog(frame, msg, "Classroom Setup", JOptionPane.ERROR_MESSAGE);
    }

    // Key derivation takes about a second; show a wait cursor meanwhile.

    private interface IoAction { void run() throws Exception; }

    private void busyIo(IoAction a) throws Exception {
        frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            a.run();
        } finally {
            frame.setCursor(Cursor.getDefaultCursor());
        }
    }

    private <T> T busy(java.util.function.Supplier<T> s) {
        frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            return s.get();
        } finally {
            frame.setCursor(Cursor.getDefaultCursor());
        }
    }
}
