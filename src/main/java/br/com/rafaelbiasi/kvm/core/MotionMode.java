package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Labeled;

/** Tratamento das fontes de posição (RF-52). */
public enum MotionMode implements Labeled {
    AUTO,
    DISPLACEMENT,
    PROPORTIONAL;
}
