package jscsssminifier;

import com.formdev.flatlaf.FlatLightLaf;
import com.google.javascript.jscomp.CompilationLevel;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.io.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.prefs.Preferences;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

public final class App {
    private final Preferences prefs = Preferences.userNodeForPackage(App.class);
    private final JFrame frame = new JFrame("JS & CSS Minifier");
    private final List<Path> files = new ArrayList<>();
    private final DefaultTableModel model = new DefaultTableModel(
            new String[] {"File", "Before", "After", "Saved", "Status"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable table = new JTable(model);
    private final JTextArea details = new JTextArea(6, 20);
    private final JTextField suffix = new JTextField(prefs.get("suffix", "_dev"));
    private final JTextField folder = new JTextField(prefs.get("folder", "custom"));
    private final JComboBox<CompilationLevel> level = new JComboBox<>(CompilationLevel.values());
    private final JCheckBox pretty = new JCheckBox("Keep JavaScript readable");
    private final JCheckBox log = new JCheckBox("Append to log.txt with this note:");
    private final JTextField note = new JTextField();
    private final JProgressBar progress = new JProgressBar();
    private final List<JButton> buttons = new ArrayList<>();
    private boolean busy;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            FlatLightLaf.setup();
            new App().show();
        });
    }

    private void show() {
        level.setSelectedIndex(Math.clamp(prefs.getInt("level", 1), 0, level.getItemCount() - 1));
        level.setToolTipText("ADVANCED renames properties and can break code that other files or HTML use");
        pretty.setSelected(prefs.getBoolean("pretty", false));
        note.setEnabled(false);
        log.addActionListener(e -> note.setEnabled(log.isSelected()));

        var settings = new JPanel(new GridLayout(0, 1, 0, 6));
        for (JComponent c : new JComponent[] {new JLabel("Suffix to remove"), suffix,
                new JLabel("Output folder (name or full path)"), folder,
                new JLabel("JavaScript optimization"), level, pretty, log, note}) settings.add(c);
        var side = new JPanel(new BorderLayout());
        side.add(settings, BorderLayout.NORTH);

        var bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        button(bar, "Add files or folders", this::choose);
        button(bar, "Clear list", () -> { files.clear(); model.setRowCount(0); details.setText(""); });

        table.setRowHeight(26);
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(240);
        table.getSelectionModel().addListSelectionListener(e -> {
            int row = table.getSelectedRow();
            if (row >= 0) details.setText(files.get(row) + "\n" + model.getValueAt(row, 4));
        });
        details.setEditable(false);
        details.setLineWrap(true);
        details.setText("Drop .js and .css files or folders onto the table.");

        var drop = new TransferHandler() {
            @Override public boolean canImport(TransferSupport s) {
                return !busy && s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }
            @Override public boolean importData(TransferSupport s) {
                if (!canImport(s)) return false;
                try {
                    for (Object f : (List<?>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor))
                        add(((File) f).toPath());
                    return true;
                } catch (Exception ex) {
                    details.setText("Couldn't read the dropped files: " + ex.getMessage());
                    return false;
                }
            }
        };
        table.setTransferHandler(drop);

        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), new JScrollPane(details));
        split.setResizeWeight(0.75);
        var bottom = new JPanel(new BorderLayout(12, 0));
        progress.setStringPainted(true);
        progress.setString("Ready");
        bottom.add(progress);
        var actions = new JPanel();
        button(actions, "Minify", this::run);
        frame.getRootPane().setDefaultButton(buttons.getLast());
        bottom.add(actions, BorderLayout.EAST);

        var root = new JPanel(new BorderLayout(16, 12));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 12, 16));
        root.add(bar, BorderLayout.NORTH);
        root.add(side, BorderLayout.WEST);
        root.add(split);
        root.add(bottom, BorderLayout.SOUTH);
        frame.setContentPane(root);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(940, 600);
        frame.setMinimumSize(new Dimension(720, 480));
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    private void button(JPanel panel, String text, Runnable action) {
        var b = new JButton(text);
        b.addActionListener(e -> action.run());
        buttons.add(b);
        panel.add(b);
    }

    private void choose() {
        var chooser = new JFileChooser(prefs.get("dir", "."));
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        chooser.setMultiSelectionEnabled(true);
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        prefs.put("dir", chooser.getCurrentDirectory().getPath());
        for (File f : chooser.getSelectedFiles()) add(f.toPath());
    }

    private static boolean supported(Path p) {
        return p.toString().toLowerCase().matches("(?s).*\\.(js|css)");
    }

    /** Explicit files are always accepted; folder contents must match the suffix. */
    private void add(Path path) {
        path = path.toAbsolutePath().normalize();
        if (Files.isDirectory(path)) {
            String wanted = suffix.getText().toLowerCase();
            try (var list = Files.list(path)) {
                var found = list.filter(p -> Files.isRegularFile(p) && supported(p)
                        && p.getFileName().toString().toLowerCase().contains(wanted)).sorted().toList();
                found.forEach(this::add);
                if (found.isEmpty()) details.setText("No matching .js or .css files in " + path);
            } catch (IOException e) {
                details.setText("Couldn't open " + path + ": " + e.getMessage());
            }
        } else if (supported(path) && !files.contains(path)) {
            files.add(path);
            model.addRow(new Object[] {path.getFileName(), size(path.toFile().length()), "", "", "Waiting"});
        }
    }

    private static String size(long bytes) {
        return bytes < 1024 ? bytes + " B" : String.format("%.1f KB", bytes / 1024.0);
    }

    /** A relative folder name is created beside the source's folder, as the old app did. */
    private Path target(Path in) {
        String name = in.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String stem = name.substring(0, dot), end = suffix.getText();
        if (!end.isEmpty() && stem.length() > end.length()
                && stem.toLowerCase().endsWith(end.toLowerCase()))
            stem = stem.substring(0, stem.length() - end.length());
        Path base = in.getParent().getParent() != null ? in.getParent().getParent() : in.getParent();
        return base.resolve(folder.getText().trim()).resolve(stem + name.substring(dot)).normalize();
    }

    private void run() {
        if (files.isEmpty() || folder.getText().isBlank()) {
            details.setText(files.isEmpty() ? "Add at least one file first." : "Enter an output folder.");
            return;
        }
        List<Path> inputs = List.copyOf(files), outputs;
        try {
            outputs = inputs.stream().map(this::target).toList();
        } catch (InvalidPathException e) {
            details.setText("The output folder isn't a valid path.");
            return;
        }
        if (new HashSet<>(outputs).size() < outputs.size()) {
            details.setText("Two files would write to the same output. Remove one or change the suffix.");
            return;
        }
        var chosen = (CompilationLevel) level.getSelectedItem();
        boolean readable = pretty.isSelected(), logging = log.isSelected();
        String message = note.getText();
        prefs.put("suffix", suffix.getText());
        prefs.put("folder", folder.getText());
        prefs.putInt("level", level.getSelectedIndex());
        prefs.putBoolean("pretty", readable);
        setBusy(true);
        progress.setMaximum(inputs.size());
        progress.setValue(0);

        new SwingWorker<String, Object[]>() {
            private int done, failed;

            @Override protected String doInBackground() throws Exception {
                var report = new StringBuilder();
                var logs = new HashMap<Path, StringBuilder>();
                int threads = Math.min(4, Runtime.getRuntime().availableProcessors());
                try (var pool = Executors.newFixedThreadPool(threads)) {
                    var jobs = new ExecutorCompletionService<Object[]>(pool);
                    for (int i = 0; i < inputs.size(); i++) {
                        int row = i;
                        jobs.submit(() -> {
                            Path in = inputs.get(row), out = outputs.get(row);
                            try {
                                long before = Files.size(in);
                                long after = Minifier.minify(in, out, chosen, readable);
                                String saved = before == 0 ? "0%" : Math.round(100.0 * (before - after) / before) + "%";
                                return new Object[] {row, size(after), saved, "Saved to " + out};
                            } catch (Throwable t) {
                                return new Object[] {row, "", "", "Failed: " + t.getMessage()};
                            }
                        });
                    }
                    for (int i = 0; i < inputs.size(); i++) {
                        Object[] r = jobs.take().get();
                        int row = (int) r[0];
                        String line = inputs.get(row).getFileName() + ": " + r[3] + "\n";
                        report.append(line);
                        logs.computeIfAbsent(outputs.get(row).getParent().getParent(), k -> new StringBuilder()).append(line);
                        publish(r);
                    }
                }
                if (logging) for (var entry : logs.entrySet()) {
                    if (entry.getKey() == null) continue;
                    try {
                        Files.createDirectories(entry.getKey());
                        Files.writeString(entry.getKey().resolve("log.txt"),
                                "\n" + LocalDateTime.now() + " " + message + "\n" + entry.getValue(),
                                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    } catch (IOException e) {
                        report.append("Couldn't write log.txt: ").append(e.getMessage()).append('\n');
                    }
                }
                return report.toString();
            }

            @Override protected void process(List<Object[]> rows) {
                for (Object[] r : rows) {
                    int row = (int) r[0];
                    for (int c = 1; c < 4; c++) model.setValueAt(r[c], row, c + 1);
                    if (((String) r[3]).startsWith("Failed")) failed++;
                    progress.setValue(++done);
                    progress.setString(done + " of " + inputs.size());
                }
            }

            @Override protected void done() {
                // process() may still be queued, so summarize after it
                SwingUtilities.invokeLater(() -> {
                    try {
                        details.setText(get());
                        progress.setString((done - failed) + " minified, " + failed + " failed");
                    } catch (Exception e) {
                        details.setText("The run stopped: " + e.getMessage());
                    }
                    setBusy(false);
                });
            }
        }.execute();
    }

    private void setBusy(boolean value) {
        busy = value;
        buttons.forEach(b -> b.setEnabled(!value));
    }
}
