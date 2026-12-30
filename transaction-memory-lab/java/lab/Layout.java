package lab;

import java.lang.instrument.Instrumentation;
import lab.Queries.Tx;

// Only the standalone layout check loads this agent.
public final class Layout {
    private static Instrumentation agent;
    public static void premain(String options, Instrumentation inst) {
        agent = inst;
    }
    public static void main(String[] args) {
        if (agent == null) throw new IllegalStateException("Run with -javaagent:build/layout.jar");
        long stride = (agent.getObjectSize(new Tx[1024])-agent.getObjectSize(new Tx[0]))/1024;
        long size = agent.getObjectSize(new Tx(1L,100001L,(byte)1));
        System.out.printf("Java shallow Tx bytes=%d, reference array stride=%d%n",size,stride);
    }
}
