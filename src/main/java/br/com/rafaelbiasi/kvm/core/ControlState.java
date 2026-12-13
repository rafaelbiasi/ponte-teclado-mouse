package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Labeled;

public enum ControlState implements Labeled {
    DISCONNECTED,
    LOCAL,
    REMOTE,
    FAILED;
}
