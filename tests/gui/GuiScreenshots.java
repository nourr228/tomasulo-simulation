package gui;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.imageio.ImageIO;
import javax.swing.*;

/**
 * GUI smoke test: drives the real setup wizard (selecting the architecture, filling every field,
 * pressing Continue), runs the simulation, steps through cycles and saves a PNG of every screen.
 *
 *   java -cp build gui.GuiScreenshots <output-folder> [tomasulo|pipeline]
 */
public final class GuiScreenshots {
    private static JFrame frame;
    private static File out;
    private static int shot;

    public static void main(String[] args) throws Exception {
        out = new File(args.length > 0 ? args[0] : "screenshots");
        out.mkdirs();
        boolean tomasulo = args.length < 2 || args[1].equals("tomasulo");
        String prefix = tomasulo ? "t" : "p";
        SwingUtilities.invokeAndWait(() -> {
            Theme.install();
            frame = new JFrame("test");
            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
            int w = Integer.getInteger("w", 1536), h = Integer.getInteger("h", 824);
            frame.setSize(w, h);
            SetupWizard wizard = new SetupWizard(setup -> {
                SimulationRunner.Result r = SimulationRunner.run(setup, c -> {});
                System.out.println("cycles=" + r.last().cycle + " error=" + r.error());
                SimulatorView v = new SimulatorView(setup, r, () -> {}, () -> {});
                frame.setContentPane(v);
                frame.revalidate();
            });
            frame.setContentPane(wizard);
            frame.setVisible(true);
        });
        pause();
        snap(prefix + "-01-architecture");
        // Pressing Continue without choosing shows the validation message.
        click("Continue");
        snap(prefix + "-02-architecture-error");
        on(() -> {
            @SuppressWarnings("unchecked")
            JComboBox<Object> combo = (JComboBox<Object>) find(c -> c instanceof JComboBox).get(0);
            combo.setSelectedIndex(tomasulo ? 1 : 2);
        });
        snap(prefix + "-03-architecture-chosen");
        click("Continue");
        click("Course example");
        snap(prefix + "-04-program");
        click("Continue");
        click("Continue");   // empty latencies -> errors
        snap(prefix + "-05-latencies-errors");
        fillInputs("1", "2", "10", "4", "2", "1");   // ADDI, L.D, MUL.D, ADD.D, S.D, BNE
        snap(prefix + "-06-latencies");
        click("Continue");
        if (tomasulo) {
            fillInputs("3", "2", "2", "3", "3");
            snap(prefix + "-07-stations");
            click("Continue");
        }
        fillInputs("64", "16", "1", "10");
        snap(prefix + "-08-cache");
        click("Continue");
        // F4 = 2, F6 = 5 (fields 31.. are F0..; R0 is field 0)
        on(() -> {
            List<Component> fields = find(c -> c instanceof Ui.Field && c.getParent() != null
                    && !(c.getParent().getParent() instanceof Ui.Input) && c.isShowing());
            ((Ui.Field) fields.get(32 + 4)).setText("2");
            ((Ui.Field) fields.get(32 + 6)).setText("5");
        });
        snap(prefix + "-09-registers");
        click("Continue");
        snap(prefix + "-10-memory");
        click("Review");
        snap(prefix + "-11-review");
        click("Start simulation");
        pause();
        snap(prefix + "-12-sim-cycle0");
        for (int i = 0; i < 6; i++) click("Next cycle");
        snap(prefix + "-13-sim-cycle6");
        clickTab("Timing diagram");
        snap(prefix + "-14-diagram-cycle6");
        clickTab("Registers");
        snap(prefix + "-15-registers");
        clickTab("Memory & cache");
        snap(prefix + "-16-memory");
        clickTab("Program");
        snap(prefix + "-17-program");
        clickTab("Overview");
        click("Show final cycle");
        snap(prefix + "-18-final-overview");
        clickTab("Timing diagram");
        snap(prefix + "-19-final-diagram");
        clickTab("Memory & cache");
        snap(prefix + "-20-final-memory");
        clickTab("Registers");
        snap(prefix + "-21-final-registers");
        SwingUtilities.invokeAndWait(() -> frame.dispose());
        System.exit(0);
    }

    private static void on(Runnable r) throws Exception { SwingUtilities.invokeAndWait(r); pause(); }

    private static void pause() throws Exception {
        Thread.sleep(350);
        SwingUtilities.invokeAndWait(() -> {});
    }

    private static List<Component> find(Predicate<Component> p) {
        List<Component> list = new ArrayList<>();
        walk(frame.getContentPane(), p, list);
        return list;
    }

    private static void walk(Component c, Predicate<Component> p, List<Component> list) {
        if (p.test(c)) list.add(c);
        if (c instanceof Container k) for (Component ch : k.getComponents()) walk(ch, p, list);
    }

    private static void click(String text) throws Exception {
        on(() -> {
            List<Component> b = find(c -> c instanceof AbstractButton ab && text.equals(ab.getText()) && c.isShowing());
            if (b.isEmpty()) throw new IllegalStateException("No button " + text);
            ((AbstractButton) b.get(0)).doClick();
        });
    }

    private static void clickTab(String text) throws Exception { click(text); }

    private static void fillInputs(String... values) throws Exception {
        on(() -> {
            List<Component> inputs = find(c -> c instanceof Ui.Input && c.isShowing());
            for (int i = 0; i < inputs.size() && i < values.length; i++) ((Ui.Input) inputs.get(i)).field.setText(values[i]);
        });
    }

    private static void snap(String name) throws Exception {
        pause();
        SwingUtilities.invokeAndWait(() -> {
            Container c = frame.getContentPane();
            // Paint at the screen's scale so text is measured exactly as on screen.
            double s = frame.getGraphicsConfiguration().getDefaultTransform().getScaleX();
            BufferedImage img = new BufferedImage((int) (c.getWidth() * s), (int) (c.getHeight() * s), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            g.scale(s, s);
            c.paint(g);
            g.dispose();
            try {
                ImageIO.write(img, "png", new File(out, name + ".png"));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        shot++;
    }
}
