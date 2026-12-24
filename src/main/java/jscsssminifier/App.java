package jscsssminifier;

import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.prefs.Preferences;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.TransferHandler;
import javax.swing.table.DefaultTableModel;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.google.javascript.jscomp.CompilationLevel;

public final class App {

    private final Preferences prefs = Preferences.userNodeForPackage(App.class);
    private final JFrame frame = new JFrame("JS & CSS Minifier");
    private final List<Path> files = new ArrayList<>();
    private final DefaultTableModel model = new DefaultTableModel(
            new String[]{"File", "Modified", "Before", "After", "Saved", "Status"}, 0) {
        @Override
        public boolean isCellEditable(int r, int c) {
            return false;
        }

        @Override
        public Class<?> getColumnClass(int c) {
            return switch (c) {
                case 1, 2, 3 ->
                    Long.class;
                case 4 ->
                    Integer.class;
                default ->
                    String.class;
            };
        }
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
    private final JCheckBox dark = new JCheckBox("Dark mode", prefs.getBoolean("dark", false));
    private final JButton cancel = new JButton("Cancel");
    private final JButton open = new JButton("Open output folder");
    private SwingWorker<String, Batch.Result> worker;
    private Path lastOut;
    private final JButton minifySelected = new JButton("Minify selected");
    private final JTextField inputFolder = new JTextField(prefs.get("input", ""));
    private final Set<Path> sources = new LinkedHashSet<>(); // what was added, so startup can reload it
    private boolean busy;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            theme(Preferences.userNodeForPackage(App.class).getBoolean("dark", false));
            new App().show();
        });
    }

    private static void theme(boolean dark) {
        if (dark) {
            FlatDarkLaf.setup();
        } else {
            FlatLightLaf.setup();
        }
        FlatLaf.updateUI();
    }

    private void show() {
        level.setSelectedIndex(Math.clamp(prefs.getInt("level", 1), 0, level.getItemCount() - 1));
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

        var settings = new JPanel(new GridLayout(0, 1, 0, 6));
        inputFolder.addActionListener(e -> loadInput());
        var inputButtons = new JPanel(new GridLayout(1, 2, 6, 0));
        button(inputButtons, "Browse…", this::browseInput);
        button(inputButtons, "Reload", this::loadInput);
        for (JComponent c : new JComponent[]{new JLabel("Input folder"), inputFolder, inputButtons,
            new JLabel("Suffix to remove"), suffix,
            new JLabel("Output folder (name or full path)"), folder,
            new JLabel("JavaScript optimization"), level, pretty, log, note, dark}) {
            settings.add(c);
        }
        var side = new JPanel(new BorderLayout());
        side.add(settings, BorderLayout.NORTH);

        var bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        button(bar, "Add files or folders", this::choose);
        button(bar, "Remove selected", this::removeSelected);
        button(bar, "Clear list", this::clearList);

        table.setRowHeight(26);
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("DELETE"), "remove");
        table.getActionMap().put("remove", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (!busy) {
                    removeSelected();
            
                }}
        });
        table.setAutoCreateRowSorter(true);
        table.getSelectionModel().addListSelectionListener(e -> {
            int n = table.getSelectedRowCount();
            minifySelected.setText(n > 0 ? "Minify selected (" + n + ")" : "Minify selected");
            minifySelected.setEnabled(!busy && n > 0);
        });
        table.addMouseListener(new java.awt.event.MouseAdapter() { // click empty space to select nothing
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                if (table.rowAtPoint(e.getPoint()) < 0) {
                    table.clearSelection();
                }
            }
        });
        table.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ESCAPE"), "none");
        table.getActionMap().put("none", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                table.clearSelection();
            }
        });
        table.getColumnModel().getColumn(0).setPreferredWidth(220);
        table.getColumnModel().getColumn(1).setPreferredWidth(130);
        table.getColumnModel().getColumn(5).setPreferredWidth(240);
        column(1, v -> v == 0 ? "" : DATE.format(Instant.ofEpochMilli(v)), false);
        column(2, App::size, true);
        column(3, App::size, true);
        column(4, v -> v + "%", true);
        table.getSelectionModel().addListSelectionListener(e -> {
            int view = table.getSelectedRow();
            if (view < 0) {
                return;
            }
            int row = table.convertRowIndexToModel(view);
            details.setText(files.get(row) + "\n" + model.getValueAt(row, 5));
        });
        details.setEditable(false);
        details.setLineWrap(true);
        details.setText("Drop .js and .css files or folders onto the table.");

        var drop = new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport s) {
                return !busy && s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }

            @Override
            public boolean importData(TransferSupport s) {
                if (!canImport(s)) {
                    return false;
                }
                try {
                    for (Object f : (List<?>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor)) {
                        addSource(((File) f).toPath());
                    }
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
        var bottom = new JPanel(new BorderLayout(12, 0));
        progress.setStringPainted(true);
        progress.setString("Ready");
        bottom.add(progress);
        var actions = new JPanel();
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

        var root = new JPanel(new BorderLayout(16, 12));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 12, 16));
        root.add(bar, BorderLayout.NORTH);
        var sideScroll = new JScrollPane(side, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sideScroll.setBorder(null);
        root.add(sideScroll, BorderLayout.WEST);
        root.add(split);
        root.add(bottom, BorderLayout.SOUTH);
        frame.setContentPane(root);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                saveSettings();
            }
        });
        frame.setMinimumSize(new Dimension(720, 480));
        restoreWindow();
        loadSources();
        frame.setVisible(true);
    }

    private void button(JPanel panel, String text, Runnable action) {
        var b = new JButton(text);
        b.addActionListener(e -> action.run());
        buttons.add(b);
        panel.add(b);
    }

    private void saveSettings() {
        prefs.put("input", inputFolder.getText());
        prefs.put("suffix", suffix.getText());
        prefs.put("folder", folder.getText());
        prefs.putInt("level", level.getSelectedIndex());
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
        if (visible) {
            frame.setLocation(saved.x, saved.y);
        } else {
            frame.setLocationRelativeTo(null);
        }
        if (prefs.getBoolean("maximized", false)) {
            frame.setExtendedState(JFrame.MAXIMIZED_BOTH);
        }
    }

    private void cancelRun() {
        if (worker != null && !worker.cancel(true)) {
            details.setText("The run has already finished.");
        }
    }

    private void clearList() {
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
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        inputFolder.setText(chooser.getSelectedFile().getPath());
        loadInput();
    }

    /**
     * Replaces the list with the matching files of the input folder.
     */
    private void loadInput() {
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
        clearList();
        prefs.put("input", dir.toString());
        addSource(dir);
    }

    /**
     * Adds what the user chose and remembers it for the next start.
     */
    private void addSource(Path path) {
        path = path.toAbsolutePath().normalize();
        sources.add(path);
        add(path);
        saveSources();
    }

    private void saveSources() {
        var saved = new StringBuilder();
        for (Path p : sources) { // a preference value has a length limit
            if (saved.length() + p.toString().length() + 1 > Preferences.MAX_VALUE_LENGTH) {
                break;
            }
            saved.append(p).append('\n');
        }
        prefs.put("sources", saved.toString());
    }

    private void loadSources() {
        for (String line : prefs.get("sources", "").split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            try {
                Path p = Path.of(line);
                sources.add(p); // kept even if missing now, e.g. a drive that is not connected
                if (Files.exists(p)) {
                    add(p);
                }
            } catch (InvalidPathException ignored) {
                // a path saved on another system
            }
        }
    }

    private void removeSelected() {
        // convert first, then remove from the highest model row down, because a sorted view's order differs
        var rows = Arrays.stream(table.getSelectedRows()).map(table::convertRowIndexToModel)
                .boxed().sorted(Comparator.reverseOrder()).toList();
        for (int row : rows) {
            sources.remove(files.get(row)); // a file that came from a folder returns when that folder reloads
            files.remove(row);
            model.removeRow(row);
        }
        saveSources();
    }

    private void openOutput() {
        try {
            Desktop.getDesktop().open(lastOut.toFile());
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException e) {
            details.setText("Couldn't open " + lastOut + ": " + e.getMessage());
        }
    }

    private static final java.time.format.DateTimeFormatter DATE
            = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(java.time.ZoneId.systemDefault());

    /**
     * Numbers stay numeric in the model so sorting is correct; this only
     * formats them for display.
     */
    private void column(int index, java.util.function.Function<Long, String> format, boolean right) {
        table.getColumnModel().getColumn(index).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
            {
                if (right) {
                    setHorizontalAlignment(SwingConstants.RIGHT);
            
                }}

            @Override
            protected void setValue(Object v) {
                setText(v instanceof Number n ? format.apply(n.longValue()) : "");
            }
        });
    }

    private void choose() {
        var chooser = new JFileChooser(prefs.get("dir", "."));
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        chooser.setMultiSelectionEnabled(true);
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        for (File f : chooser.getSelectedFiles()) {
            addSource(f.toPath());
        }
    }

    private static boolean supported(Path p) {
        return p.toString().toLowerCase().matches("(?s).*\\.(js|css)");
    }

    /**
     * Explicit files are always accepted; folder contents must match the
     * suffix.
     */
    private void add(Path path) {
        path = path.toAbsolutePath().normalize();
        if (Files.isDirectory(path)) {
            String wanted = suffix.getText().toLowerCase();
            try (var list = Files.list(path)) {
                var found = list.filter(p -> Files.isRegularFile(p) && supported(p)
                        && p.getFileName().toString().toLowerCase().contains(wanted)).sorted().toList();
                found.forEach(this::add);
                if (found.isEmpty()) {
                    details.setText("No matching .js or .css files in " + path);
                }
            } catch (IOException e) {
                details.setText("Couldn't open " + path + ": " + e.getMessage());
            }
        } else if (supported(path) && !files.contains(path)) {
            files.add(path);
            prefs.put("dir", path.getParent().toString());
            model.addRow(new Object[]{path.getFileName().toString(), path.toFile().lastModified(),
                path.toFile().length(), null, null, "Waiting"});
        }
    }

    private static String size(long bytes) {
        return bytes < 1024 ? bytes + " B" : String.format("%.1f KB", bytes / 1024.0);
    }

    private void run(boolean selectedOnly) {
        if (files.isEmpty() || folder.getText().isBlank()) {
            details.setText(files.isEmpty() ? "Add at least one file first." : "Enter an output folder.");
            return;
        }
        var rows = selectedOnly
                ? Arrays.stream(table.getSelectedRows()).map(table::convertRowIndexToModel).sorted().boxed().toList()
                : java.util.stream.IntStream.range(0, files.size()).boxed().toList();
        List<Path> inputs = rows.stream().map(files::get).toList(), outputs;
        try {
            outputs = inputs.stream().map(p -> Batch.target(p, suffix.getText(), folder.getText())).toList();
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

            @Override
            protected String doInBackground() throws Exception {
                return Batch.run(inputs, outputs, chosen, readable, message, this::publish);
            }

            @Override
            protected void process(List<Batch.Result> results) {
                for (var r : results) {
                    int row = rows.get(r.row());
                    model.setValueAt(r.ok() ? r.after() : null, row, 3);
                    model.setValueAt(r.ok() ? r.savedPercent() : null, row, 4);
                    model.setValueAt(r.message(), row, 5);
                    if (!r.ok()) {
                        failed++; 
                    }else if (lastOut == null) {
                        lastOut = outputs.get(r.row()).getParent();
                    }
                    progress.setValue(++done);
                    progress.setString(done + " of " + inputs.size());
                }
            }

            @Override
            protected void done() {
                // process() may still be queued, so summarize after it
                SwingUtilities.invokeLater(() -> {
                    try {
                        if (isCancelled()) {
                            for (int i : rows) {
                                if ("Waiting".equals(model.getValueAt(i, 5))) {
                                    model.setValueAt("Cancelled", i, 5);
                                }
                            }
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
        buttons.forEach(b -> b.setEnabled(!value));
        cancel.setEnabled(value);
        minifySelected.setEnabled(!value && table.getSelectedRowCount() > 0);
        open.setEnabled(!value && lastOut != null);
    }
}
