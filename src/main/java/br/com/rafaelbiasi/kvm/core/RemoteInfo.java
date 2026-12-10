package br.com.rafaelbiasi.kvm.core;

import java.util.List;

/**
 * O que o programa do computador remoto informou (RF-123).
 *
 * @param layout telas, em pixels reais; nulo se não formarem um conjunto válido
 * @param names nome e monitor de cada tela, na ordem de {@code layout}
 * @param speed velocidade do ponteiro no Windows, de 1 a 20
 * @param positions a posição real pode ser usada: os dois lados a suportam, e a velocidade do
 *     adaptador permite
 */
public record RemoteInfo(
        ScreenLayout layout,
        List<String> names,
        String system,
        int speed,
        boolean acceleration,
        boolean easeBetweenScreens,
        boolean locked,
        boolean absoluteAll,
        boolean positions) {
    /** Pixels por unidade de deslocamento em cada velocidade do Windows, sem a aceleração. */
    private static final double[] MULTIPLIERS = {
        1 / 32.0, 1 / 16.0, 1 / 8.0, 2 / 8.0, 3 / 8.0, 4 / 8.0, 5 / 8.0, 6 / 8.0, 7 / 8.0, 1, 1.25,
        1.5, 1.75, 2, 2.25, 2.5, 2.75, 3, 3.25, 3.5
    };

    public RemoteInfo {
        names = List.copyOf(names);
    }

    public static double pixelsPerUnit(int speed) {
        return MULTIPLIERS[Math.clamp(speed, 1, 20) - 1];
    }

    public double pixelsPerUnit() {
        return pixelsPerUnit(speed);
    }
}
