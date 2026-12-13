package br.com.rafaelbiasi.kvm.core;

/**
 * Etapa da travessia pelo portal e pela borda de retorno, com o que cada etapa acumula. O {@link
 * Controller} mede distâncias e decide; aqui ficam as etapas e as passagens entre elas.
 *
 * <ul>
 *   <li>{@code LOCAL_NEAR} → {@code LOCAL_READY}: {@link #ready}; de volta por {@link #notReady}.
 *   <li>Etapa local → {@code REMOTE_ARRIVED}: {@link #entering}, a ida; pelo portal, só de {@code
 *       LOCAL_READY}, e pelo atalho, de qualquer uma.
 *   <li>{@code REMOTE_ARRIVED} → {@code REMOTE_AWAY}: {@link #away}.
 *   <li>{@code REMOTE_AWAY} → {@code RETURN_PENDING}: {@link #pending}; de volta por {@link
 *       #dropped} ou {@link #recentered}.
 *   <li>Qualquer etapa remota → {@code LOCAL_NEAR}: {@link #left}, a volta.
 * </ul>
 *
 * <p>Usado só pela thread de captura. O que outras threads leem, como a captura em andamento e o
 * {@link ControlState}, fica no {@link Controller}.
 */
final class Crossing {
    enum Stage {
        /**
         * Controle local; o portal só funciona depois de o ponteiro se afastar da borda (RF-31).
         */
        LOCAL_NEAR,
        /** Controle local; o portal funciona. */
        LOCAL_READY,
        /**
         * Controle do computador remoto; a borda de retorno só funciona depois de o ponteiro se
         * afastar dela desde a ida (RF-57).
         */
        REMOTE_ARRIVED,
        /** Controle do computador remoto; a borda de retorno funciona. */
        REMOTE_AWAY,
        /** Na borda de retorno com algo pressionado: a volta espera a soltura de tudo. */
        RETURN_PENDING
    }

    private Stage stage = Stage.LOCAL_NEAR;

    /** A orientação de soltar tudo para atravessar está à mostra. */
    private boolean releaseHintShown;

    /** Posição local do ponteiro na ida, para a volta pelo atalho. */
    private Point lastLocal;

    /** Pixels empurrados contra a borda de retorno, já afastado dela (RF-57). */
    private int pushed;

    /** Fração de pixel acumulada pela sensibilidade, ainda não enviada. */
    private double restX;

    private double restY;

    Stage stage() {
        return stage;
    }

    boolean portalReady() {
        return stage == Stage.LOCAL_READY;
    }

    boolean returnEdgeWorks() {
        return stage == Stage.REMOTE_AWAY || stage == Stage.RETURN_PENDING;
    }

    boolean returnPending() {
        return stage == Stage.RETURN_PENDING;
    }

    // ---------------------------------------------------------------- controle local

    /** O ponteiro se afastou da borda dos portais: o portal passa a funcionar (RF-31). */
    void ready() {
        stage = Stage.LOCAL_READY;
    }

    /**
     * O portal volta a exigir o afastamento: portais armados, monitores ou borda mudados, ou a
     * sessão de volta. Não muda nada durante o controle do computador remoto, em que o portal já
     * não funciona.
     */
    void notReady() {
        if (stage == Stage.LOCAL_READY) {
            stage = Stage.LOCAL_NEAR;
        }
    }

    /**
     * Mostra a orientação de soltar tudo para atravessar. Verdadeiro se ela não estava à mostra.
     */
    boolean showReleaseHint() {
        boolean shown = releaseHintShown;
        releaseHintShown = true;
        return !shown;
    }

    /** Tira a orientação de soltar tudo. Verdadeiro se ela estava à mostra. */
    boolean dropReleaseHint() {
        boolean shown = releaseHintShown;
        releaseHintShown = false;
        return shown;
    }

    // ---------------------------------------------------------------- ida e volta

    /** Ida ao computador remoto, com o ponteiro local em {@code cursor}. */
    void entering(Point cursor) {
        stage = Stage.REMOTE_ARRIVED;
        lastLocal = cursor;
        releaseHintShown = false;
        pushed = 0;
        restX = 0;
        restY = 0;
    }

    /** Fim do controle do computador remoto. */
    void left() {
        stage = Stage.LOCAL_NEAR;
        pushed = 0;
    }

    Point lastLocal() {
        return lastLocal;
    }

    // ---------------------------------------------------------------- controle do computador
    // remoto

    /** O ponteiro se afastou da borda de retorno desde a ida: ela passa a funcionar (RF-57). */
    void away() {
        if (stage == Stage.REMOTE_ARRIVED) {
            stage = Stage.REMOTE_AWAY;
        }
    }

    /** Empurrado contra a borda de retorno com algo pressionado: a volta espera a soltura. */
    void pending() {
        if (stage == Stage.REMOTE_AWAY) {
            stage = Stage.RETURN_PENDING;
        }
    }

    /** A volta que esperava a soltura deixa de esperar. */
    void dropped() {
        if (stage == Stage.RETURN_PENDING) {
            stage = Stage.REMOTE_AWAY;
        }
    }

    /** O ponteiro foi levado ao centro (RF-104): a volta pendente e o empurrão se perdem. */
    void recentered() {
        dropped();
        pushed = 0;
    }

    /**
     * Soma o empurrão contra a borda de retorno, se ele conta; senão, recomeça do zero. Devolve o
     * total.
     */
    int push(boolean counts, int pushedBack) {
        pushed = counts ? pushed + pushedBack : 0;
        return pushed;
    }

    /**
     * Deslocamento com a sensibilidade, em pixels inteiros; a fração fica para o próximo. Nulo se
     * ainda não somar um pixel.
     */
    Point scaled(int dx, int dy, double sensitivity) {
        restX += dx * sensitivity;
        restY += dy * sensitivity;
        int px = (int) (restX + Math.copySign(1e-9, restX));
        int py = (int) (restY + Math.copySign(1e-9, restY));
        if (px == 0 && py == 0) {
            return null;
        }
        restX -= px;
        restY -= py;
        return new Point(px, py);
    }
}
