package io.modelforge;

/** mf-rng-v1: SplitMix64; unsigned rejection sampling eliminates modulo bias. */
public final class StableRandom {
    private long state;
    public StableRandom(long seed){state=seed;}
    public long state(){return state;}
    public void restore(long value){state=value;}
    public long nextLong(){long z=(state+=0x9E3779B97F4A7C15L);z=(z^(z>>>30))*0xBF58476D1CE4E5B9L;z=(z^(z>>>27))*0x94D049BB133111EBL;return z^(z>>>31);}
    public int nextInt(int bound){if(bound<1)throw new IllegalArgumentException("Positive bound required");long r=nextLong()>>>1;long value=r%bound;while(r-value+(bound-1)<0){r=nextLong()>>>1;value=r%bound;}return (int)value;}
}
