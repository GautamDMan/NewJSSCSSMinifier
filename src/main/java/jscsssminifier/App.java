package jscsssminifier;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.google.javascript.jscomp.CompilationLevel;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.prefs.Preferences;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

public final class App {
    private final Preferences prefs = Preferences.userNodeForPackage(App.class);
    private final JFrame frame = new JFrame("JS & CSS Minifier");
    private final List<Path> files = new ArrayList<>();
    private final DefaultTableModel model = new DefaultTableModel(
            new String[] {"File", "Modified", "Before", "After", "Saved", "Status"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
        @Override public Class<?> getColumnClass(int c) {
            return switch (c) { case 1, 2, 3 -> Long.class; case 4 -> Integer.class; default -> String.class; };
        }
    };
    private final JTable table = new JTable(model);
    private final JTextArea details = new JTextArea(6, 20);
    private final JTextField suffix = new JTextField(prefs.get("suffix", "_dev"));
    private final JTextField outputFolder = new JTextField(prefs.get("output", ""));
    // BUNDLE only joins files and does not minify, so it is not offered
    private final JComboBox<CompilationLevel> level = new JComboBox<>(Arrays.stream(CompilationLevel.values())
            .filter(l -> !l.name().equals("BUNDLE")).toArray(CompilationLevel[]::new));
    private final JCheckBox pretty = new JCheckBox("Keep JavaScript readable");
    private final JCheckBox log = new JCheckBox("Append to log.txt with this note:");
    private final JTextField note = new JTextField();
    private final JProgressBar progress = new JProgressBar();
    private final List<JButton> buttons = new ArrayList<>();
    private final JCheckBox dark = new JCheckBox("Dark mode", prefs.getBoolean("dark", false));
    private final JButton cancel = new JButton("Cancel");
    private final JButton open = new JButton("Open output folder");
    private SwingWorker<String, Batch.Result> worker;
    private Path lastOut;
    private final JButton minifySelected = new JButton("Minify selected");
    private final JTextField inputFolder = new JTextField(prefs.get("input", ""));
    private final Set<Path> sources = new LinkedHashSet<>(); // what was added, so startup can reload it
    private String loadedInput; // the input folder last loaded, so Reload keeps a manually changed output
    private boolean busy;

    public static void main(String[] args) {
        if (args.length > 0) { // command line mode: no window
            System.exit(Cli.run(args, System.out, System.err));
        }
        SwingUtilities.invokeLater(() -> {
            theme(Preferences.userNodeForPackage(App.class).getBoolean("dark", false));
            new App().show();
        });
    }

    private static void theme(boolean dark) {
        if (dark) FlatDarkLaf.setup(); else FlatLightLaf.setup();
        // rounder controls with room inside them; read by FlatLaf, ignored by other looks
        UIManager.put("Button.arc", 10);
        UIManager.put("Component.arc", 10);
        UIManager.put("TextComponent.arc", 10);
        UIManager.put("ProgressBar.arc", 10);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("Button.margin", new javax.swing.plaf.InsetsUIResource(6, 16, 6, 16));
        FlatLaf.updateUI();
    }

    private void show() {
        try {
            level.setSelectedItem(CompilationLevel.valueOf(prefs.get("jsLevel", "SIMPLE_OPTIMIZATIONS")));
        } catch (IllegalArgumentException e) {
            level.setSelectedItem(CompilationLevel.SIMPLE_OPTIMIZATIONS); // a saved level this version no longer has
        }
        level.setToolTipText("ADVANCED renames properties and can break code that other files or HTML use");
        pretty.setSelected(prefs.getBoolean("pretty", false));
        log.setSelected(prefs.getBoolean("log", false));
        note.setText(prefs.get("note", ""));
        note.setEnabled(log.isSelected());
        log.addActionListener(e -> note.setEnabled(log.isSelected()));
        dark.addActionListener(e -> {
            prefs.putBoolean("dark", dark.isSelected());
            theme(dark.isSelected());
        });

        inputFolder.addActionListener(e -> loadInput());
        inputFolder.setToolTipText("The folder to read .js and .css files from");
        outputFolder.setToolTipText("Chosen automatically beside the input folder. Leave empty to use a folder named custom beside each source folder.");
        var folders = folderRows();
        loadedInput = inputFolder.getText().isBlank() ? null : inputFolder.getText();
        suffix.setColumns(14);
        var settings = new JPanel();
        settings.setLayout(new BoxLayout(settings, BoxLayout.Y_AXIS));
        settings.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 8)); // keeps a scroll bar off the controls
        for (var g : List.of(group("Suffix to remove", suffix), group("JavaScript optimization", level, pretty),
                group("Log file", log, note), group("Appearance", dark))) {
            settings.add(g);
            settings.add(Box.createVerticalStrut(20));
        }
        var side = new JPanel(new BorderLayout());
        side.add(settings, BorderLayout.NORTH);

        table.setRowHeight(32);
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.setDefaultRenderer(String.class, new Cell());
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setAutoCreateRowSorter(true);
        table.getSelectionModel().addListSelectionListener(e -> {
            int n = table.getSelectedRowCount();
            minifySelected.setText(n > 0 ? "Minify selected (" + n + ")" : "Minify selected");
            minifySelected.setEnabled(!busy && n > 0);
        });
        table.addMouseListener(new java.awt.event.MouseAdapter() { // click empty space to select nothing
            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                if (table.rowAtPoint(e.getPoint()) < 0) table.clearSelection();
            }
        });
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ESCAPE"), "none");
        table.getActionMap().put("none", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { table.clearSelection(); }
        });
        table.getColumnModel().getColumn(0).setPreferredWidth(220);
        table.getColumnModel().getColumn(1).setPreferredWidth(160);
        table.getColumnModel().getColumn(1).setMinWidth(150);
        table.getColumnModel().getColumn(5).setPreferredWidth(240);
        column(1, v -> v == 0 ? "" : DATE.format(Instant.ofEpochMilli(v)), false);
        column(2, App::size, true);
        column(3, App::size, true);
        column(4, v -> v + "%", true);
        table.getSelectionModel().addListSelectionListener(e -> {
            int view = table.getSelectedRow();
            if (view < 0) return;
            int row = table.convertRowIndexToModel(view);
            details.setText(files.get(row) + "\n" + model.getValueAt(row, 5));
        });
        details.setEditable(false);
        details.setLineWrap(true);
        details.setMargin(new Insets(10, 12, 10, 12));
        details.setText("Choose an input folder, or drop .js and .css files or folders onto the table.");

        var drop = new TransferHandler() {
            @Override public boolean canImport(TransferSupport s) {
                return !busy && s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }
            @Override public boolean importData(TransferSupport s) {
                if (!canImport(s)) return false;
                try {
                    for (Object f : (List<?>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor))
                        addSource(((File) f).toPath());
                    return true;
                } catch (UnsupportedFlavorException | IOException ex) {
                    details.setText("Couldn't read the dropped files: " + ex.getMessage());
                    return false;
                }
            }
        };
        table.setTransferHandler(drop);

        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), new JScrollPane(details));
        split.setResizeWeight(0.75);
        split.setBorder(null); // the two panes keep their own borders, so nothing is drawn twice
        split.setDividerSize(14);
        split.setContinuousLayout(true);
        var bottom = new JPanel(new BorderLayout(20, 0));
        progress.setStringPainted(true);
        progress.setString("Ready");
        bottom.add(progress);
        var actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        cancel.setEnabled(false);
        cancel.addActionListener(e -> cancelRun());
        open.setEnabled(false);
        open.addActionListener(e -> openOutput());
        actions.add(open);
        actions.add(cancel);
        minifySelected.setEnabled(false);
        minifySelected.addActionListener(e -> run(true));
        actions.add(minifySelected);
        button(actions, "Minify all", () -> run(false));
        frame.getRootPane().setDefaultButton(buttons.getLast());
        bottom.add(actions, BorderLayout.EAST);

        var root = new JPanel(new BorderLayout(24, 18));
        root.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));
        root.add(folders, BorderLayout.NORTH);
        var sideScroll = new JScrollPane(side, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sideScroll.setBorder(null);
        root.add(sideScroll, BorderLayout.WEST);
        root.add(split);
        root.add(bottom, BorderLayout.SOUTH);
        frame.setContentPane(root);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { saveSettings(); }
        });
        frame.setMinimumSize(new Dimension(800, 580));
        restoreWindow();
        loadSources();
        frame.setVisible(true);
    }

    /** Each section is a bold heading with its controls under it. */
    private static JPanel group(String title, JComponent... parts) {
        var g = new JPanel();
        g.setLayout(new BoxLayout(g, BoxLayout.Y_AXIS));
        var head = new JLabel(title);
        head.setFont(head.getFont().deriveFont(Font.BOLD));
        head.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
        head.setAlignmentX(Component.LEFT_ALIGNMENT);
        g.add(head);
        for (int i = 0; i < parts.length; i++) {
            parts[i].setAlignmentX(Component.LEFT_ALIGNMENT);
            g.add(parts[i]);
            if (i < parts.length - 1) g.add(Box.createVerticalStrut(8));
        }
        g.setAlignmentX(Component.LEFT_ALIGNMENT);
        g.setMaximumSize(new Dimension(Integer.MAX_VALUE, g.getPreferredSize().height));
        return g;
    }

    /** A table cell with room on both sides, kept even when the cell is focused. */
    @SuppressWarnings("serial")
    private static class Cell extends javax.swing.table.DefaultTableCellRenderer {
        @Override public void setBorder(javax.swing.border.Border ignored) {
            super.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
        }
    }

    private JButton newButton(String text, Runnable action) {
        var b = new JButton(text);
        b.addActionListener(e -> action.run());
        buttons.add(b);
        return b;
    }

    private void button(JPanel panel, String text, Runnable action) {
        panel.add(newButton(text, action));
    }

    /** The input and output paths, one below the other, as wide as the window. */
    private JPanel folderRows() {
        var browseIn = newButton("Browse…", this::browseInput);
        var reload = newButton("Reload", this::loadInput);
        var browseOut = newButton("Browse…", this::browseOutput);
        var clear = newButton("Clear all", this::clearAll);
        clear.setToolTipText("Clears the list and both folders");
        // all four buttons get the width of the widest one
        var four = List.of(browseIn, reload, browseOut, clear);
        int width = four.stream().mapToInt(b -> b.getPreferredSize().width).max().orElse(0);
        for (var b : four) b.setPreferredSize(new Dimension(width, b.getPreferredSize().height));
        var panel = new JPanel(new GridBagLayout());
        var c = new GridBagConstraints();
        c.insets = new Insets(0, 0, 6, 8);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridy = 0;
        panel.add(new JLabel("Input folder"), c);
        c.gridx = 1;
        c.weightx = 1;
        panel.add(inputFolder, c);
        c.gridx = 2;
        c.weightx = 0;
        panel.add(browseIn, c);
        c.gridx = 3;
        c.insets = new Insets(0, 0, 6, 0);
        panel.add(reload, c);
        c.gridy = 1;
        c.gridx = 0;
        c.insets = new Insets(0, 0, 0, 8);
        panel.add(new JLabel("Output folder"), c);
        c.gridx = 1;
        c.weightx = 1;
        panel.add(outputFolder, c);
        c.gridx = 2;
        c.weightx = 0;
        panel.add(browseOut, c);
        c.gridx = 3;
        panel.add(clear, c);
        return panel;
    }

    private void saveSettings() {
        prefs.put("input", inputFolder.getText());
        prefs.put("suffix", suffix.getText());
        prefs.put("output", outputFolder.getText());
        prefs.put("jsLevel", ((CompilationLevel) level.getSelectedItem()).name());
        prefs.putBoolean("pretty", pretty.isSelected());
        prefs.putBoolean("log", log.isSelected());
        prefs.put("note", note.getText());
        boolean maximized = (frame.getExtendedState() & JFrame.MAXIMIZED_BOTH) == JFrame.MAXIMIZED_BOTH;
        prefs.putBoolean("maximized", maximized);
        if (!maximized) { // a maximized window's size is not worth keeping
            var b = frame.getBounds();
            prefs.putInt("x", b.x);
            prefs.putInt("y", b.y);
            prefs.putInt("w", b.width);
            prefs.putInt("h", b.height);
        }
    }

    private void restoreWindow() {
        frame.setSize(prefs.getInt("w", 940), prefs.getInt("h", 680));
        var saved = new Rectangle(prefs.getInt("x", 0), prefs.getInt("y", 0), frame.getWidth(), frame.getHeight());
        boolean visible = prefs.getInt("w", 0) > 0 && Arrays.stream(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
                .anyMatch(d -> d.getDefaultConfiguration().getBounds().contains(saved.x + 50, saved.y + 20));
        if (visible) frame.setLocation(saved.x, saved.y); else frame.setLocationRelativeTo(null);
        if (prefs.getBoolean("maximized", false)) frame.setExtendedState(JFrame.MAXIMIZED_BOTH);
    }

    private void cancelRun() {
        if (worker != null && !worker.cancel(true)) details.setText("The run has already finished.");
    }

    private void clearAll() {
        resetList();
        inputFolder.setText("");
        outputFolder.setText("");
        loadedInput = null;
        saveSettings();
    }

    private void resetList() {
        files.clear();
        model.setRowCount(0);
        details.setText("");
        lastOut = null;
        open.setEnabled(false);
        sources.clear();
        saveSources();
    }

    private void browseInput() {
        var chooser = new JFileChooser(inputFolder.getText().isBlank() ? prefs.get("dir", ".") : inputFolder.getText());
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        inputFolder.setText(chooser.getSelectedFile().getPath());
        loadInput();
    }

    private void browseOutput() {
        String start = outputFolder.getText().isBlank() ? inputFolder.getText() : outputFolder.getText();
        var chooser = new JFileChooser(start.isBlank() ? prefs.get("dir", ".") : start);
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION)
            outputFolder.setText(chooser.getSelectedFile().getPath());
    }

    /** Replaces the list with the matching files of the input folder. */
    private void loadInput() {
        if (busy) { // the list is in use by the running job
            return;
        }
        Path dir;
        try {
            dir = Path.of(inputFolder.getText().trim());
        } catch (InvalidPathException e) {
            details.setText("The input folder isn't a valid path.");
            return;
        }
        if (inputFolder.getText().isBlank() || !Files.isDirectory(dir)) {
            details.setText("Input folder not found: " + inputFolder.getText());
            return;
        }
        boolean newFolder = !dir.toString().equals(loadedInput);
        resetList();
        loadedInput = dir.toString();
        inputFolder.setText(loadedInput);
        prefs.put("input", loadedInput);
        // a new input folder picks its own output folder: a folder named custom beside it
        if (newFolder) outputFolder.setText((dir.getParent() != null ? dir.getParent() : dir).resolve("custom").toString());
        addSource(dir);
    }

    /** Adds what the user chose and remembers it for the next start. */
    private void addSource(Path path) {
        path = path.toAbsolutePath().normalize();
        sources.add(path);
        add(path);
        saveSources();
    }

    private void saveSources() {
        var saved = new StringBuilder();
        for (Path p : sources) { // a preference value has a length limit
            if (saved.length() + p.toString().length() + 1 > Preferences.MAX_VALUE_LENGTH) break;
            saved.append(p).append('\n');
        }
        prefs.put("sources", saved.toString());
    }

    private void loadSources() {
        for (String line : prefs.get("sources", "").split("\n")) {
            if (line.isBlank()) continue;
            try {
                Path p = Path.of(line);
                sources.add(p); // kept even if missing now, e.g. a drive that is not connected
                if (Files.exists(p)) add(p);
            } catch (InvalidPathException ignored) {
                // a path saved on another system
            }
        }
    }

    private void openOutput() {
        try {
            Desktop.getDesktop().open(lastOut.toFile());
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException e) {
            details.setText("Couldn't open " + lastOut + ": " + e.getMessage());
        }
    }

    private static final java.time.format.DateTimeFormatter DATE =
            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(java.time.ZoneId.systemDefault());

    /** Numbers stay numeric in the model so sorting is correct; this only formats them for display. */
    private void column(int index, java.util.function.Function<Long, String> format, boolean right) {
        table.getColumnModel().getColumn(index).setCellRenderer(new Cell() {
            { if (right) setHorizontalAlignment(SwingConstants.RIGHT); }
            @Override protected void setValue(Object v) {
                setText(v instanceof Number n ? format.apply(n.longValue()) : "");
            }
        });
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
            prefs.put("dir", path.getParent().toString());
            model.addRow(new Object[] {path.getFileName().toString(), path.toFile().lastModified(),
                    path.toFile().length(), null, null, "Waiting"});
        }
    }

    private static String size(long bytes) {
        return bytes < 1024 ? bytes + " B" : String.format("%.1f KB", bytes / 1024.0);
    }

    private void run(boolean selectedOnly) {
        if (files.isEmpty()) {
            details.setText("Add at least one file first.");
            return;
        }
        var rows = selectedOnly
                ? Arrays.stream(table.getSelectedRows()).map(table::convertRowIndexToModel).sorted().boxed().toList()
                : java.util.stream.IntStream.range(0, files.size()).boxed().toList();
        List<Path> inputs = rows.stream().map(files::get).toList(), outputs;
        try {
            outputs = inputs.stream().map(p -> Batch.target(p, suffix.getText(), outputFolder.getText())).toList();
        } catch (InvalidPathException e) {
            details.setText("The output folder isn't a valid path.");
            return;
        }
        if (new HashSet<>(outputs).size() < outputs.size()) {
            details.setText("Two files would write to the same output. Change the suffix or use a different input folder.");
            return;
        }
        var chosen = (CompilationLevel) level.getSelectedItem();
        boolean readable = pretty.isSelected(), logging = log.isSelected();
        String message = logging ? note.getText() : null;
        saveSettings();
        lastOut = null;
        for (int row : rows) {
            model.setValueAt(null, row, 3);
            model.setValueAt(null, row, 4);
            model.setValueAt("Waiting", row, 5);
        }
        setBusy(true);
        progress.setMaximum(inputs.size());
        progress.setValue(0);

        worker = new SwingWorker<>() {
            private int done, failed;

            @Override protected String doInBackground() throws Exception {
                return Batch.run(inputs, outputs, chosen, readable, message, this::publish);
            }

            @Override protected void process(List<Batch.Result> results) {
                for (var r : results) {
                    int row = rows.get(r.row());
                    model.setValueAt(r.ok() ? r.after() : null, row, 3);
                    model.setValueAt(r.ok() ? r.savedPercent() : null, row, 4);
                    model.setValueAt(r.message(), row, 5);
                    if (!r.ok()) failed++;
                    else if (lastOut == null) lastOut = outputs.get(r.row()).getParent();
                    progress.setValue(++done);
                    progress.setString(done + " of " + inputs.size());
                }
            }

            @Override protected void done() {
                // process() may still be queued, so summarize after it
                SwingUtilities.invokeLater(() -> {
                    try {
                        if (isCancelled()) {
                            for (int i : rows)
                                if ("Waiting".equals(model.getValueAt(i, 5))) model.setValueAt("Cancelled", i, 5);
                            details.setText("Cancelled. Files already being processed may still have been saved.");
                            progress.setString("Cancelled after " + done + " of " + inputs.size());
                            setBusy(false);
                            return;
                        }
                        details.setText(get());
                        progress.setString((done - failed) + " minified, " + failed + " failed");
                    } catch (ExecutionException e) {
                        Throwable cause = e.getCause() != null ? e.getCause() : e;
                        String reason = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getName();
                        details.setText("The run stopped: " + reason);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    setBusy(false);
                });
            }
        };
        worker.execute();
    }

    private void setBusy(boolean value) {
        busy = value;
        inputFolder.setEditable(!value); // Enter in this box reloads the list, which a running job must not see
        outputFolder.setEditable(!value);
        buttons.forEach(b -> b.setEnabled(!value));
        cancel.setEnabled(value);
        minifySelected.setEnabled(!value && table.getSelectedRowCount() > 0);
        open.setEnabled(!value && lastOut != null);
    }
}
