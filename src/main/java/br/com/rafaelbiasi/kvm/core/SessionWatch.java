package br.com.rafaelbiasi.kvm.core;

/**
 * Sessão do Windows (RF-67): suspensa por bloqueio, troca de usuário ou acesso remoto, e quando ela
 * pode voltar. Os horários vêm de quem chama, em nanossegundos.
 *
 * <p>Muda só pela thread de captura; {@link #suspended} pode ser lida de qualquer thread.
 */
final class SessionWatch {
    private static final long MILLI = 1_000_000L;

    /** Tempo mínimo suspensa antes de voltar, para a mudança de sessão assentar. */
    static final long SETTLE = 700 * MILLI;

    /**
     * Depois da volta, tempo em que uma mudança de monitores ainda é atribuída à troca de sessão
     * (RF-72).
     */
    static final long MONITOR_GRACE = 5_000 * MILLI;

    private volatile boolean suspended;
    private long suspendedAt;
    private boolean everResumed;
    private long resumedAt;

    boolean suspended() {
        return suspended;
    }

    void suspend(long now) {
        suspended = true;
        suspendedAt = now;
    }

    /** Suspensa há tempo bastante para voltar, se a sessão estiver disponível. */
    boolean settled(long now) {
        return suspended && now - suspendedAt > SETTLE;
    }

    void resume(long now) {
        suspended = false;
        everResumed = true;
        resumedAt = now;
    }

    /** Uma mudança de monitores agora vem da troca de sessão e não desarma os portais (RF-72). */
    boolean explainsMonitorChange(long now) {
        return suspended || everResumed && now - resumedAt < MONITOR_GRACE;
    }
}
