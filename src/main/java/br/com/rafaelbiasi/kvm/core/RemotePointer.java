package br.com.rafaelbiasi.kvm.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Ponteiro do computador remoto. Combina posição absoluta, exata mas restrita à tela principal, com
 * deslocamentos relativos, que alcançam todas as telas de forma estimada (Anexo A.8).
 *
 * <p>Com a posição real informada pelo programa do computador remoto, usa só deslocamentos
 * relativos, em todas as telas, e a posição recebida corrige a estimativa (RF-127).
 */
public final class RemotePointer {
    private enum Device {
        ABSOLUTE,
        RELATIVE
    }

    /** Mensagens a enviar e quantos pixels foram empurrados para além da borda de retorno. */
    public record Move(List<Report> reports, int pushedBack) {}

    private final ScreenLayout layout;
    private final Side side;
    private final boolean absoluteReachesAll;
    private final boolean relativeButtons;

    private Point position;

    /** O ponteiro real está onde uma mensagem absoluta o deixou. */
    private boolean exact = true;

    private int buttons;
    private @Nullable Device buttonDevice;
    private boolean relativeUsed;
    private double unitsX;
    private double unitsY;

    // Posição real (RF-127).
    private boolean tracking;

    /** Pixels por unidade no computador remoto, sem a aceleração. */
    private double trackedPixelsPerUnit = 1;

    /**
     * Converte o movimento para 1 pixel por unidade, em vez de usar a velocidade do computador
     * remoto.
     */
    private boolean oneToOne;

    private boolean realAtEdge;
    private double estimateX;
    private double estimateY;

    public RemotePointer(
            ScreenLayout layout, Side side, boolean absoluteReachesAll, ButtonMode mode) {
        this.layout = layout;
        this.side = side;
        this.absoluteReachesAll = absoluteReachesAll;
        this.relativeButtons =
                !absoluteReachesAll
                        && (mode == ButtonMode.RELATIVE
                                || mode == ButtonMode.AUTO && !layout.single());
        this.position = layout.restPoint(side);
    }

    public Point position() {
        return position;
    }

    public boolean exact() {
        return exact;
    }

    public int buttons() {
        return buttons;
    }

    public ScreenLayout layout() {
        return layout;
    }

    public @Nullable Screen screen() {
        return layout.at(position.x(), position.y());
    }

    /** A tela de um ponto vindo de {@link ScreenLayout#nearest} ou de um passeio: sempre há uma. */
    private Screen screenAt(Point p) {
        return Objects.requireNonNull(layout.at(p.x(), p.y()), "ponto fora das telas");
    }

    /** Verdadeiro se o próximo movimento só puder ser feito por deslocamento. */
    public boolean movesRelatively() {
        return tracking || !absoluteReachesAll && (!onPrimary() || relativeHold());
    }

    /** O retorno exige o empurrão adicional do RF-101. Com a posição real, não (RF-128). */
    public boolean needsExtraPush() {
        return !tracking && !absoluteReachesAll && !onPrimary();
    }

    // ---------------------------------------------------------------- posição real (RF-127 a
    // RF-129)

    public boolean tracking() {
        return tracking;
    }

    /** Passa a usar a posição real. Só deve ser chamado sem botões pressionados. */
    public void track(double pixelsPerUnit, boolean oneToOne) {
        tracking = true;
        trackedPixelsPerUnit = pixelsPerUnit;
        this.oneToOne = oneToOne;
        exact = false;
        unitsX = 0;
        unitsY = 0;
        estimateX = 0;
        estimateY = 0;
    }

    /** Volta às regras da seção 4.17, a partir da última estimativa (RF-129). */
    public void untrack() {
        tracking = false;
        exact = false;
        unitsX = 0;
        unitsY = 0;
    }

    /** Posição informada pelo computador remoto: corrige a estimativa. */
    public void real(Point p) {
        position = layout.nearest(p.x(), p.y());
        realAtEdge = layout.distanceToReturnEdge(side, position) == 0;
        estimateX = 0;
        estimateY = 0;
    }

    /** Posição pedida ao programa do computador remoto (RF-130), ainda não confirmada. */
    public void placed(Point p) {
        position = layout.nearest(p.x(), p.y());
        realAtEdge = false;
        estimateX = 0;
        estimateY = 0;
    }

    /** Continua de outro ponteiro quando as telas mudam durante o controle (RF-126). */
    public void continueFrom(RemotePointer old) {
        position = layout.nearest(old.position.x(), old.position.y());
        exact = false;
        buttons = old.buttons;
        buttonDevice = old.buttonDevice;
        relativeUsed = old.relativeUsed || old.buttons != 0;
        tracking = old.tracking;
        trackedPixelsPerUnit = old.trackedPixelsPerUnit;
        oneToOne = old.oneToOne;
    }

    /**
     * Só deslocamentos, enviados na hora. O retorno exige que o computador remoto tenha informado o
     * ponteiro na borda de retorno e que o usuário continue empurrando (RF-128).
     */
    private Move trackedMove(int dx, int dy) {
        double ppu = trackedPixelsPerUnit;
        unitsX += oneToOne ? dx / ppu : dx;
        unitsY += oneToOne ? dy / ppu : dy;
        estimateX += oneToOne ? dx : dx * ppu;
        estimateY += oneToOne ? dy : dy * ppu;
        int px = (int) estimateX;
        int py = (int) estimateY;
        estimateX -= px;
        estimateY -= py;
        List<Report> out = new ArrayList<>();
        flushUnits(out, true);
        ScreenLayout.Walk walk = layout.walk(position, px, py, null);
        int push =
                realAtEdge && layout.distanceToReturnEdge(side, walk.end()) == 0
                        ? Math.max(0, side.opposite().along(walk.overflowX(), walk.overflowY()))
                        : 0;
        position = walk.end();
        exact = false;
        return new Move(out, push);
    }

    private boolean onPrimary() {
        return screen() == layout.primary();
    }

    private boolean relativeHold() {
        return buttons != 0 && buttonDevice == Device.RELATIVE;
    }

    /** Um botão pressionado por mensagem absoluta não pode sair da tela principal. */
    private @Nullable Screen confinement() {
        return buttons != 0 && buttonDevice == Device.ABSOLUTE && !absoluteReachesAll
                ? layout.primary()
                : null;
    }

    public Move move(int dx, int dy) {
        if (tracking) {
            return trackedMove(dx, dy);
        }
        ScreenLayout.Walk walk = layout.walk(position, dx, dy, confinement());
        Side back = side.opposite();
        int push =
                layout.distanceToReturnEdge(side, walk.end()) == 0
                        ? Math.max(0, back.along(walk.overflowX(), walk.overflowY()))
                        : 0;

        List<Report> out = new ArrayList<>();
        Screen destination = walk.legs().getLast().screen();
        boolean absoluteEnd =
                absoluteReachesAll || destination == layout.primary() && !relativeHold();
        if (absoluteEnd) {
            if (!exact || !walk.end().equals(position)) {
                out.add(absolute(walk.end(), 0, true));
            }
            settle(walk.end());
        } else {
            int first = 0;
            if (onPrimary() && !relativeHold()) {
                // Parte de um ponto exato, junto à borda em comum, e a cruza com uma unidade
                // inteira.
                while (walk.legs().get(first).screen() == layout.primary()) {
                    first++;
                }
                Point exit = walk.legs().get(first - 1).to();
                ScreenLayout.Leg leg = walk.legs().get(first++);
                out.add(absolute(exit, 0, false));
                unitsX =
                        leg.from().x()
                                - exit.x()
                                + (leg.to().x() - leg.from().x()) / leg.screen().pixelsPerUnit();
                unitsY =
                        leg.from().y()
                                - exit.y()
                                + (leg.to().y() - leg.from().y()) / leg.screen().pixelsPerUnit();
            }
            for (int i = first; i < walk.legs().size(); i++) {
                ScreenLayout.Leg leg = walk.legs().get(i);
                Point from = i == 0 ? leg.from() : walk.legs().get(i - 1).to();
                unitsX += (leg.to().x() - from.x()) / leg.screen().pixelsPerUnit();
                unitsY += (leg.to().y() - from.y()) / leg.screen().pixelsPerUnit();
            }
            // O excesso também é enviado: se a estimativa estiver adiantada, o ponteiro real chega
            // à borda.
            unitsX += walk.overflowX() / destination.pixelsPerUnit();
            unitsY += walk.overflowY() / destination.pixelsPerUnit();
            flushUnits(out, true);
            position = walk.end();
            exact = false;
        }
        return new Move(out, push);
    }

    /** Leva o ponteiro a um ponto a partir de uma posição conhecida da tela principal (RF-100). */
    public List<Report> placeAt(Point wanted) {
        Point target = layout.nearest(wanted.x(), wanted.y());
        Screen screen = screenAt(target);
        List<Report> out = new ArrayList<>();
        if (absoluteReachesAll || screen == layout.primary()) {
            out.add(absolute(target, 0, false));
            settle(target);
            return out;
        }
        List<ScreenLayout.Hop> hops = layout.path(layout.primary(), screen);
        Point start = hops.getFirst().exit(target);
        out.add(absolute(start, 0, false));
        settle(start);
        follow(hops, target, out);
        return out;
    }

    /**
     * Vai da posição atual até um ponto, respeitando botões pressionados; usado no modo
     * Proporcional.
     */
    public List<Report> goTo(Point wanted) {
        Screen confined = confinement();
        Point target =
                confined != null
                        ? confined.box().clamp(wanted.x(), wanted.y())
                        : layout.nearest(wanted.x(), wanted.y());
        Screen screen = screenAt(target);
        if (target.equals(position) && (exact || screen != layout.primary() || relativeHold())) {
            return List.of();
        }
        List<Report> out = new ArrayList<>();
        if (absoluteReachesAll || screen == layout.primary() && !relativeHold()) {
            out.add(absolute(target, 0, true));
            settle(target);
        } else if (onPrimary() && !relativeHold()) {
            return placeAt(target);
        } else {
            follow(layout.path(screenAt(position), screen), target, out);
        }
        return out;
    }

    private void follow(List<ScreenLayout.Hop> hops, Point target, List<Report> out) {
        for (ScreenLayout.Hop hop : hops) {
            Point exit = hop.exit(target);
            boolean horizontal = hop.direction().horizontal();
            // Primeiro acompanha a borda, depois a cruza: assim nunca passa por áreas sem tela.
            leg(
                    horizontal
                            ? new Point(position.x(), exit.y())
                            : new Point(exit.x(), position.y()),
                    hop.a(),
                    out);
            leg(exit, hop.a(), out);
            Point entry = hop.entry(exit);
            unitsX += entry.x() - exit.x();
            unitsY += entry.y() - exit.y();
            flushUnits(out, false);
            position = entry;
        }
        leg(target, screenAt(target), out);
        exact = false;
    }

    private void leg(Point to, Screen screen, List<Report> out) {
        unitsX += (to.x() - position.x()) / screen.pixelsPerUnit();
        unitsY += (to.y() - position.y()) / screen.pixelsPerUnit();
        flushUnits(out, false);
        position = to;
    }

    public List<Report> button(int mask, boolean down) {
        if (down && buttons == 0) {
            buttonDevice =
                    !tracking && !relativeButtons && exact ? Device.ABSOLUTE : Device.RELATIVE;
        }
        int next = down ? buttons | mask : buttons & ~mask;
        if (next == buttons) {
            return List.of();
        }
        buttons = next;
        return List.of(inPlace(Objects.requireNonNull(buttonDevice), 0));
    }

    public Report wheel(int steps) {
        Device device =
                buttons != 0
                        ? Objects.requireNonNull(buttonDevice) // definido ao pressionar
                        : exact && !tracking ? Device.ABSOLUTE : Device.RELATIVE;
        return inPlace(device, steps);
    }

    /** Solta os botões sem mover o ponteiro, inclusive fora da tela principal (RF-99). */
    public List<Report> neutral() {
        buttons = 0;
        List<Report> out = new ArrayList<>();
        // Com a posição real, nada absoluto: o ponteiro pode ter sido movido no próprio computador
        // remoto.
        if (relativeUsed || !exact || tracking) {
            out.add(new Report.Relative(0, 0, 0, 0, false));
        }
        if (exact && !tracking) {
            out.add(absolute(position, 0, false));
        }
        relativeUsed = false;
        unitsX = 0;
        unitsY = 0;
        return out;
    }

    /** Posição absoluta em um ponto da tela principal, sem alterar o estado; usada nos testes. */
    public Report probe(int xInPrimary, int yInPrimary) {
        Box p = layout.primary().box();
        return absolute(new Point(p.x() + xInPrimary, p.y() + yInPrimary), 0, false);
    }

    private Report inPlace(Device device, int wheel) {
        if (device == Device.ABSOLUTE) {
            return absolute(position, wheel, false);
        }
        relativeUsed = true;
        return new Report.Relative(0, 0, buttons, wheel, false);
    }

    private void settle(Point p) {
        position = p;
        exact = true;
        unitsX = 0;
        unitsY = 0;
    }

    private void flushUnits(List<Report> out, boolean motion) {
        // A folga evita que 0,9999999 seja adiado por arredondamento.
        int x = (int) (unitsX + Math.copySign(1e-6, unitsX));
        int y = (int) (unitsY + Math.copySign(1e-6, unitsY));
        if (x != 0 || y != 0) {
            unitsX -= x;
            unitsY -= y;
            out.add(new Report.Relative(x, y, buttons, 0, motion));
        }
    }

    private Report.Absolute absolute(Point p, int wheel, boolean motion) {
        Box area = absoluteReachesAll ? layout.bounds() : layout.primary().box();
        return new Report.Absolute(
                scale(p.x() - area.x(), area.w()),
                scale(p.y() - area.y(), area.h()),
                buttonDevice == Device.ABSOLUTE ? buttons : 0,
                wheel,
                motion);
    }

    static int scale(int pixel, int size) {
        return (int) Math.clamp((long) pixel * 4096 / size, 0, 4095);
    }
}
