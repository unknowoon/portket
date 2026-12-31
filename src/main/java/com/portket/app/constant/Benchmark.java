package com.portket.app.constant;

public enum Benchmark {
    KOSPI("^KS11"),
    SP500("^GSPC"),
    NONE(null);

    private final String ticker;

    Benchmark(String ticker) {
        this.ticker = ticker;
    }

    public String ticker() {
        return ticker;
    }
}
