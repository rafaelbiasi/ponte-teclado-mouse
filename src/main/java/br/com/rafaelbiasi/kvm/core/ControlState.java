package br.com.rafaelbiasi.kvm.core;

public enum ControlState implements Labeled {
    DISCONNECTED,
    LOCAL,
    REMOTE,
    FAILED;
}
