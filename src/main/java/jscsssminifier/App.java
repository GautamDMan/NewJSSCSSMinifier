package jscsssminifier;

import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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
            new String[]{"File", "Before", "After", "Saved", "Status"}, 0) {
        @Override
        public boolean isCellEditable(int r, int c) {
            return false;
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
    private final JCheckBox dark = new JCheckBox("Dark mode", prefs.getBoolean("dark", true));
    private final JButton cancel = new JButton("Cancel");
    private final JButton open = new JButton("Open output folder");
    private SwingWorker<String, Batch.Result> worker;
    private Path lastOut;
    private boolean busy;

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            theme(Preferences.userNodeForPackage(App.class).getBoolean("dark", true));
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
        note.setEnabled(false);
        log.addActionListener(e -> note.setEnabled(log.isSelected()));
        dark.addActionListener(e -> {
            prefs.putBoolean("dark", dark.isSelected());
            theme(dark.isSelected());
        });

        var settings = new JPanel(new GridLayout(0, 1, 0, 6));
        for (JComponent c : new JComponent[]{new JLabel("Suffix to remove"), suffix,
            new JLabel("Output folder (name or full path)"), folder,
            new JLabel("JavaScript optimization"), level, pretty, log, note, dark}) {
            settings.add(c);
        }
        var side = new JPanel(new BorderLayout());
        side.add(settings, BorderLayout.NORTH);

        var bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        button(bar, "Add files or folders", this::choose);
        button(bar, "Remove selected", this::removeSelected);
        button(bar, "Clear list", () -> {
            files.clear();
            model.setRowCount(0);
            details.setText("");
            lastOut = null;
            open.setEnabled(false);
        });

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
        table.getColumnModel().getColumn(0).setPreferredWidth(240);
        table.getSelectionModel().addListSelectionListener(e -> {
            int row = table.getSelectedRow();
            if (row >= 0) {
                details.setText(files.get(row) + "\n" + model.getValueAt(row, 4));
            }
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
                        add(((File) f).toPath());
                    }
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
        cancel.setEnabled(false);
        cancel.addActionListener(e -> {
            if (worker != null) {
                worker.cancel(true);
        
            }});
        open.setEnabled(false);
        open.addActionListener(e -> openOutput());
        actions.add(open);
        actions.add(cancel);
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

    private void removeSelected() {
        int[] rows = table.getSelectedRows();
        for (int i = rows.length - 1; i >= 0; i--) {
            int row = table.convertRowIndexToModel(rows[i]);
            files.remove(row);
            model.removeRow(row);
        }
    }

    private void openOutput() {
        try {
            Desktop.getDesktop().open(lastOut.toFile());
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException e) {
            details.setText("Couldn't open " + lastOut + ": " + e.getMessage());
        }
    }

    private void choose() {
        var chooser = new JFileChooser(prefs.get("dir", "."));
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        chooser.setMultiSelectionEnabled(true);
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        prefs.put("dir", chooser.getCurrentDirectory().getPath());
        for (File f : chooser.getSelectedFiles()) {
            add(f.toPath());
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
            model.addRow(new Object[]{path.getFileName(), size(path.toFile().length()), "", "", "Waiting"});
        }
    }

    private static String size(long bytes) {
        return bytes < 1024 ? bytes + " B" : String.format("%.1f KB", bytes / 1024.0);
    }

    private void run() {
        if (files.isEmpty() || folder.getText().isBlank()) {
            details.setText(files.isEmpty() ? "Add at least one file first." : "Enter an output folder.");
            return;
        }
        List<Path> inputs = List.copyOf(files), outputs;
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
        prefs.put("suffix", suffix.getText());
        prefs.put("folder", folder.getText());
        prefs.putInt("level", level.getSelectedIndex());
        prefs.putBoolean("pretty", readable);
        lastOut = null;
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
                    model.setValueAt(r.ok() ? size(r.after()) : "", r.row(), 2);
                    model.setValueAt(r.ok() ? r.saved() : "", r.row(), 3);
                    model.setValueAt(r.message(), r.row(), 4);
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
                            for (int i = 0; i < model.getRowCount(); i++) {
                                if ("Waiting".equals(model.getValueAt(i, 4))) {
                                    model.setValueAt("Cancelled", i, 4);
                                }
                            }
                            details.setText("Cancelled. Files already being processed may still have been saved.");
                            progress.setString("Cancelled after " + done + " of " + inputs.size());
                            setBusy(false);
                            return;
                        }
                        details.setText(get());
                        progress.setString((done - failed) + " minified, " + failed + " failed");
                    } catch (Exception e) {
                        details.setText("The run stopped: " + e.getMessage());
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
        open.setEnabled(!value && lastOut != null);
    }
}
