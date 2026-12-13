package demo;

public record Price(int cents) {
    public Price {
        if (cents < 0) throw new IllegalArgumentException("Negative price");
    }
}
