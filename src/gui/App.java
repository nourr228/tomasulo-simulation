package gui;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.geom.Arc2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import javax.swing.*;

/**
 * Entry point of the GUI (M6).
 *
 *   javac -d build src/... ; java -cp build gui.App
 *
 * The window shows the setup wizard first; "Start simulation" runs the chosen engine in the
 * background (a loading overlay shows progress), then switches to the simulator screen.
 */
public final class App {
    private final JFrame frame = new JFrame("Tomasulo Studio — CSEN 702 Microprocessors");
    private final CardLayout cards = new CardLayout();
    private final JPanel root = new JPanel(cards);
    private SetupWizard wizard;
    private final Overlay overlay = new Overlay();

    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "lcd");
        System.setProperty("swing.aatext", "true");
        SwingUtilities.invokeLater(() -> new App().open());
    }

    public JFrame frame() { return frame; }

    public void open() {
        Theme.install();
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setIconImage(appIcon());
        root.setBackground(Theme.BG);
        newWizard();
        frame.setContentPane(root);
        frame.setGlassPane(overlay);
        frame.setMinimumSize(new Dimension(1180, 740));
        frame.setSize(1480, 920);
        frame.setLocationRelativeTo(null);
        frame.setExtendedState(JFrame.MAXIMIZED_BOTH);
        frame.setVisible(true);
    }

    private void newWizard() {
        if (wizard != null) root.remove(wizard);
        wizard = new SetupWizard(this::start);
        root.add(wizard, "wizard");
        cards.show(root, "wizard");
        root.revalidate();
    }

    /** Runs the simulation in the background, then opens the simulator screen. */
    public void start(SimSetup setup) {
        overlay.show("Simulating " + setup.sourceName + "…", 0);
        SwingWorker<SimulationRunner.Result, Integer> worker = new SwingWorker<>() {
            @Override protected SimulationRunner.Result doInBackground() {
                return SimulationRunner.run(setup, this::publish);
            }
            @Override protected void process(List<Integer> cycles) {
                overlay.show("Simulating " + setup.sourceName + "…", cycles.get(cycles.size() - 1));
            }
            @Override protected void done() {
                overlay.hideOverlay();
                SimulationRunner.Result result;
                try {
                    result = get();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(frame, "The simulation failed: " + ex.getMessage(),
                            "Simulation", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                if (result.snapshots().isEmpty()) {
                    JOptionPane.showMessageDialog(frame, result.error(), "Simulation could not start", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                showSimulator(setup, result);
            }
        };
        worker.execute();
    }

    private void showSimulator(SimSetup setup, SimulationRunner.Result result) {
        for (Component c : root.getComponents()) if (c instanceof SimulatorView) root.remove(c);
        SimulatorView view = new SimulatorView(setup, result,
                () -> { wizard.showReview(); cards.show(root, "wizard"); },
                this::newWizard);
        root.add(view, "sim");
        cards.show(root, "sim");
        root.revalidate();
        view.requestFocusInWindow();
    }

    private static Image appIcon() {
        BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        Theme.smooth(g);
        g.setPaint(new GradientPaint(0, 0, Theme.ACCENT, 64, 64, Theme.CYAN));
        g.fill(new RoundRectangle2D.Double(0, 0, 64, 64, 18, 18));
        Ui.icon(Ui.Glyph.CHIP, 40, Color.WHITE).paintIcon(null, g, 12, 12);
        g.dispose();
        return img;
    }

    /** Semi-transparent overlay with a spinner shown while the simulation runs. */
    private static final class Overlay extends JComponent {
        private String text = "";
        private int cycle;
        private double angle;
        private final Timer spin = new Timer(16, e -> { angle += 7; repaint(); });

        Overlay() {
            addMouseListener(new MouseAdapter() { });   // swallow clicks while visible
        }

        void show(String text, int cycle) {
            this.text = text;
            this.cycle = cycle;
            setVisible(true);
            if (!spin.isRunning()) spin.start();
            repaint();
        }

        void hideOverlay() {
            spin.stop();
            setVisible(false);
        }

        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            Theme.smooth(g);
            g.setColor(Theme.alpha(Theme.BG, 200));
            g.fillRect(0, 0, getWidth(), getHeight());
            int w = 360, h = 150, x = (getWidth() - w) / 2, y = (getHeight() - h) / 2;
            g.setColor(Theme.CARD);
            g.fill(new RoundRectangle2D.Double(x, y, w, h, 20, 20));
            g.setColor(Theme.BORDER);
            g.draw(new RoundRectangle2D.Double(x, y, w, h, 20, 20));
            g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(Theme.BORDER);
            g.drawOval(x + 30, y + 45, 56, 56);
            g.setColor(Theme.ACCENT);
            g.draw(new Arc2D.Double(x + 30, y + 45, 56, 56, -angle, 100, Arc2D.OPEN));
            g.setFont(Theme.H3);
            g.setColor(Theme.TEXT);
            g.drawString(text, x + 110, y + 68);
            g.setFont(Theme.SMALL);
            g.setColor(Theme.MUTED);
            g.drawString(cycle == 0 ? "Preparing the engine" : "Cycle " + cycle, x + 110, y + 92);
            g.dispose();
        }
    }
}
