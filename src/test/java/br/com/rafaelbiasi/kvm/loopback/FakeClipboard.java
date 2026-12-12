package br.com.rafaelbiasi.kvm.loopback;

import br.com.rafaelbiasi.kvm.clipboard.ClipboardSync;

/** Área de transferência simulada: os testes não tocam na do usuário. */
final class FakeClipboard implements ClipboardSync.SystemClipboard {
    private long sequence = 1;
    private String text;
    private boolean confidential;

    /** O usuário copiou um texto. */
    synchronized void copy(String t, boolean secret) {
        text = t;
        confidential = secret;
        sequence++;
    }

    synchronized String text() {
        return text;
    }

    @Override
    public synchronized long sequence() {
        return sequence;
    }

    @Override
    public synchronized ClipboardSync.Content read() {
        return new ClipboardSync.Content(text, confidential);
    }

    @Override
    public synchronized boolean write(String t) {
        text = t;
        confidential = false;
        sequence++;
        return true;
    }
}
