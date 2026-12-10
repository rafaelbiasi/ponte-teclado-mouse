package br.com.rafaelbiasi.kvm.core;

public record Point(int x, int y) {
    public double distance(Point o) {
        return Math.hypot(x - o.x, y - o.y);
    }
}
