package br.com.rafaelbiasi.kvm.core;

import br.com.rafaelbiasi.kvm.i18n.Texts;

/**
 * Opção com um texto para a interface. Nas constantes, o texto vem da chave {@code
 * Classe.CONSTANTE}, no idioma em uso (RF-149).
 */
public interface Labeled {
    default String label() {
        return Texts.get(Texts.key((Enum<?>) this));
    }
}
