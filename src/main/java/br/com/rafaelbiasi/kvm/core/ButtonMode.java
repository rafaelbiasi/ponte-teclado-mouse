package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Labeled;

/** Tipo de mensagem usado para os botões do mouse (Anexo A.8). */
public enum ButtonMode implements Labeled {
    AUTO,
    ABSOLUTE,
    RELATIVE;
}
