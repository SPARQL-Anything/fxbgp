package io.github.sparqlanything.fxbgp.stream;

import io.github.sparqlanything.model.IRIArgument;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.sparql.algebra.op.OpBGP;
import org.apache.jena.sparql.core.BasicPattern;
import org.apache.jena.sparql.engine.QueryIterator;
import org.apache.jena.vocabulary.RDF;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.util.Properties;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Fan-out stress test (Proposition 2). BGP: ?x ?p ?v . ?x rdf:_K ?l over a CSV with N rows (root fan-out N).
 *   first: K = 1 (awaited slot first, no waiting)  -> expected flat memory
 *   last:  K = N (awaited slot last, all root matches wait) -> expected memory linear in N
 * Usage:
 *   generate <csvPath> <rows>
 *   run <csvPath> <rows> <first|last>
 * Output (run): rows, position, K, results, timeMs, peakLiveHeapMB, maxHeapMB, status
 */
public class FanOutStressTest {

    private static final int COLUMNS = 10;

    public static void main(String[] args) throws Exception {
        if (args[0].equals("generate")) {
            generate(new File(args[1]), Integer.parseInt(args[2]));
        } else {
            run(new File(args[1]), Integer.parseInt(args[2]), args[3]);
        }
    }

    static void generate(File csv, int rows) throws IOException {
        Random r = new Random(42);
        try (BufferedWriter w = new BufferedWriter(new FileWriter(csv))) {
            for (int i = 0; i < rows; i++) {
                StringBuilder sb = new StringBuilder();
                for (int c = 0; c < COLUMNS; c++) {
                    if (c > 0) sb.append(',');
                    for (int k = 0; k < 10; k++) sb.append((char) ('a' + r.nextInt(26)));
                }
                w.write(sb.toString());
                w.newLine();
            }
        }
    }

    static void run(File csv, int rows, String position) {
        int k = position.equals("last") ? rows : 1;
        Node x = NodeFactory.createVariable("x"), p = NodeFactory.createVariable("p"),
                v = NodeFactory.createVariable("v"), l = NodeFactory.createVariable("l");
        BasicPattern bp = new BasicPattern();
        bp.add(Triple.create(x, p, v));
        bp.add(Triple.create(x, NodeFactory.createURI(RDF.getURI() + "_" + k), l));

        Properties properties = new Properties();
        properties.setProperty(IRIArgument.LOCATION.toString(), csv.getAbsolutePath());
        properties.setProperty(IRIArgument.MEDIA_TYPE.toString(), "text/csv");

        // Sample live heap (usage after the latest GC) to estimate retained memory
        AtomicLong peakLive = new AtomicLong();
        Thread sampler = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                long live = 0;
                for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
                    MemoryUsage u = pool.getCollectionUsage();
                    if (pool.getType() == MemoryType.HEAP && u != null) live += u.getUsed();
                }
                peakLive.accumulateAndGet(live, Math::max);
                try { Thread.sleep(20); } catch (InterruptedException e) { return; }
            }
        });
        sampler.setDaemon(true);

        long results = 0;
        String status = "OK";
        System.gc();
        sampler.start();
        long t0 = System.currentTimeMillis();
        try {
            QueryIterator it = new FXStreamExecutor().exec(new OpBGP(bp), properties);
            while (it.hasNext()) { it.next(); results++; }
        } catch (OutOfMemoryError e) {
            status = "OOM";
        } catch (Exception e) {
            status = "ERROR:" + e.getClass().getSimpleName();
        }
        long t1 = System.currentTimeMillis();
        sampler.interrupt();

        System.out.printf("%d\t%s\t%d\t%d\t%d\t%.1f\t%.1f\t%s%n", rows, position, k, results, t1 - t0,
                peakLive.get() / 1048576.0, Runtime.getRuntime().maxMemory() / 1048576.0, status);
    }
}