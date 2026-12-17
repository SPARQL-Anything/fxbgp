package io.github.sparqlanything.fxbgp.stream;

import io.github.sparqlanything.engine.FacadeX;
import io.github.sparqlanything.fxbgp.Analyser;
import io.github.sparqlanything.fxbgp.AnalyserGrounder;
import io.github.sparqlanything.fxbgp.BGPTestAbstract;
import io.github.sparqlanything.fxbgp.FXBGPAnnotation;
import io.github.sparqlanything.fxbgp.FXModel;
import io.github.sparqlanything.fxbgp.stream.BMAUtils;
import io.github.sparqlanything.model.OpComponentsAnalyser;
import org.apache.commons.io.IOUtils;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.query.Query;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.sparql.algebra.Algebra;
import org.apache.jena.sparql.algebra.op.OpBGP;
import org.apache.jena.sparql.algebra.op.OpService;
import org.apache.jena.sparql.core.BasicPattern;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/**
 * Standalone analysis (rebuttal, 9r1p W1/Q1). Counts real-world BGPs "at risk of waiting":
 * some subject has both a branching pattern (variable predicate, rdfs:member or fx:anySlot)
 * and a sibling pattern with a constant predicate other than rdf:type.
 * Also recomputes the Section 8.3 figures to validate the extraction.
 * Outputs: AT_RISK.md (summary) and AT_RISK.csv (one row per BGP).
 */
public class AtRiskOfWaitingTest extends BGPTestAbstract {

    private static final String FX_PROPERTIES = "http://sparql.xyz/facade-x/ns/properties";
    private static final String ANY_SLOT = FacadeX.ANY_SLOT_URI;
    private static final String RDFS_MEMBER = RDFS.member.getURI();
    private static final Node RDF_TYPE = RDF.type.asNode();
    private static final Pattern NUMBER_SLOT = Pattern.compile(Pattern.quote(RDF.getURI()) + "_\\d+");
    private static final int TIMEOUT_SECONDS = 5;

    private static final List<String> RDF_HINTS = Arrays.asList(
            "text/turtle", "application/n-triples", "application/rdf+xml", "application/ld+json",
            "application/n-quads", "application/trig", "text/n3",
            ".ttl", ".nt", ".rdf", ".owl", ".jsonld", ".nq", ".trig", ".n3");

    public AtRiskOfWaitingTest() {
        super(FXModel.getFXModel());
    }

    /** A BGP extracted from a SERVICE clause, with fx:properties triples removed. */
    static class Extracted {
        final String query; final int bgpx; final BasicPattern bp; final boolean rdfSource;
        Extracted(String query, int bgpx, BasicPattern bp, boolean rdfSource) {
            this.query = query; this.bgpx = bgpx; this.bp = bp; this.rdfSource = rdfSource;
        }
    }

    // ---------- extraction (independent of FXBGPUtils: does NOT skip fx:anySlot BGPs) ----------

    static List<Extracted> extract(String name, String query) {
        final List<Extracted> out = new ArrayList<>();
        OpComponentsAnalyser visitor = new OpComponentsAnalyser() {
            List<BasicPattern> bgps = null;
            List<Triple> props = null;
            String service = null;

            @Override
            public void visit(OpService opService) {
                bgps = new ArrayList<>();
                props = new ArrayList<>();
                Node s = opService.getService();
                service = s.isURI() ? s.getURI() : s.toString();
                super.visit(opService);
                boolean rdf = isRdfSource(service, props);
                for (BasicPattern bp : bgps) {
                    out.add(new Extracted(name, out.size() + 1, bp, rdf));
                }
                bgps = null; props = null; service = null;
            }

            @Override
            public void visit(OpBGP opBGP) {
                if (bgps != null) {
                    BasicPattern bp = new BasicPattern();
                    for (Triple t : opBGP.getPattern().getList()) {
                        if (t.getSubject().isURI() && t.getSubject().getURI().equals(FX_PROPERTIES)) {
                            props.add(t);
                        } else {
                            bp.add(t);
                        }
                    }
                    bgps.add(bp);
                }
                super.visit(opBGP);
            }
        };
        try {
            Query q = QueryFactory.create(query.replace("%", ""));
            Algebra.compile(q).visit(visitor);
        } catch (Exception e) {
            return null; // parse error
        }
        return out;
    }

    static boolean isRdfSource(String service, List<Triple> props) {
        List<String> values = new ArrayList<>();
        if (service != null) values.add(service.toLowerCase());
        for (Triple t : props) {
            Node o = t.getObject();
            values.add((o.isLiteral() ? o.getLiteralLexicalForm() : o.toString()).toLowerCase());
        }
        for (String v : values) {
            for (String h : RDF_HINTS) {
                if (h.startsWith(".") ? v.endsWith(h) || v.contains(h + ",") : v.contains(h)) return true;
            }
        }
        return false;
    }

    // ---------- structural properties ----------

    static boolean isBranching(Node p) {
        return p.isVariable() || (p.isURI() && (p.getURI().equals(RDFS_MEMBER) || p.getURI().equals(ANY_SLOT)));
    }

    static boolean isNumberSlot(Node p) {
        return p.isURI() && NUMBER_SLOT.matcher(p.getURI()).matches();
    }

    /** Patterns whose predicate is a variable, rdf:type, rdfs:member or fx:anySlot (k in the paper). */
    static int k(BasicPattern bp) {
        int k = 0;
        for (Triple t : bp.getList()) {
            if (isBranching(t.getPredicate()) || t.getPredicate().equals(RDF_TYPE)) k++;
        }
        return k;
    }

    static int countPredicate(BasicPattern bp, String uri) {
        int c = 0;
        for (Triple t : bp.getList()) {
            if (t.getPredicate().isURI() && t.getPredicate().getURI().equals(uri)) c++;
        }
        return c;
    }

    /** Constant sibling predicates of branching patterns, per subject; empty if not at risk. */
    static Set<String> atRiskSiblings(BasicPattern bp, boolean numberSlotOnly) {
        Map<Node, List<Node>> preds = new LinkedHashMap<>();
        for (Triple t : bp.getList()) {
            preds.computeIfAbsent(t.getSubject(), x -> new ArrayList<>()).add(t.getPredicate());
        }
        Set<String> siblings = new TreeSet<>();
        for (List<Node> ps : preds.values()) {
            boolean branching = false;
            for (Node p : ps) if (isBranching(p)) branching = true;
            if (!branching) continue;
            for (Node p : ps) {
                if (p.isURI() && !isBranching(p) && !p.equals(RDF_TYPE) && (!numberSlotOnly || isNumberSlot(p))) {
                    siblings.add(p.getURI());
                }
            }
        }
        return siblings;
    }

    /** Number of valid annotations (= BTPs), -1 on timeout or error. */
    static int btps(Analyser analyser, BasicPattern bp, ExecutorService executor) {
        Future<Set<FXBGPAnnotation>> f = executor.submit(() -> analyser.annotate(new OpBGP(bp), true));
        try {
            Set<FXBGPAnnotation> anns = f.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return anns == null ? -1 : anns.size();
        } catch (Exception e) {
            return -1;
        } finally {
            f.cancel(true);
        }
    }

    private static String pct(int a, int b) {
        return b == 0 ? "-" : String.format(Locale.ROOT, "%.1f%%", 100.0 * a / b);
    }

    // ---------- main ----------

    @Test
    public void run() throws IOException, URISyntaxException {
        File folder = new File(getClass().getClassLoader().getResource("./real-world-queries/").toURI());
        File[] files = folder.listFiles((d, n) -> n.endsWith(".rq"));
        Arrays.sort(files, Comparator.comparing(File::getName));

        Analyser analyser = new AnalyserGrounder(properties, FXM());
        ExecutorService executor = Executors.newCachedThreadPool();

        int parseErrors = 0, extracted = 0, empty = 0, rdf = 0, unsat = 0, unknownSat = 0, kept = 0;
        int singleRoot = 0, covered = 0, depthBounded = 0, member2 = 0, anySlot2 = 0;
        int atRisk = 0, atRiskCovered = 0, atRiskNum = 0, atRiskNumCovered = 0;
        int queriesWithKept = 0, singleBgpQueries = 0, singleBgpCovered = 0;
        List<String> numberSlotCases = new ArrayList<>();
        List<Integer> btpCounts = new ArrayList<>();

        try (PrintStream csv = new PrintStream(new FileOutputStream("./AT_RISK.csv"))) {
            csv.println("query,bgpx,size,singleRoot,k,covered,depthBounded,btps,atRisk,atRiskNumberSlot,siblings");
            for (File file : files) {
                String query = IOUtils.toString(file.toURI(), StandardCharsets.UTF_8);
                List<Extracted> bgps = extract(file.getName(), query);
                if (bgps == null) { parseErrors++; continue; }
                extracted += bgps.size();
                int keptInQuery = 0; boolean lastCovered = false;
                for (Extracted e : bgps) {
                    if (e.bp.isEmpty()) { empty++; continue; }
                    if (e.rdfSource) { rdf++; continue; }
                    int n = btps(analyser, e.bp, executor);
                    if (n == 0) { unsat++; continue; }
                    if (n < 0) unknownSat++; else btpCounts.add(n);
                    kept++; keptInQuery++;

                    boolean sr = BMAUtils.singleRoot(e.bp);
                    int k = k(e.bp);
                    boolean cov = sr && k <= 1, db = sr && k == 0;
                    Set<String> sib = atRiskSiblings(e.bp, false);
                    Set<String> sibNum = atRiskSiblings(e.bp, true);

                    if (sr) singleRoot++;
                    if (cov) covered++;
                    if (db) depthBounded++;
                    if (sr && !cov) {
                        if (countPredicate(e.bp, RDFS_MEMBER) >= 2) member2++;
                        if (countPredicate(e.bp, ANY_SLOT) >= 2) anySlot2++;
                    }
                    if (!sib.isEmpty()) { atRisk++; if (cov) atRiskCovered++; }
                    if (!sibNum.isEmpty()) {
                        atRiskNum++; if (cov) atRiskNumCovered++;
                        numberSlotCases.add(e.query + " #" + e.bgpx + (cov ? " (covered)" : "") + ": " + sibNum);
                    }
                    lastCovered = cov;
                    csv.println(String.join(",", e.query, String.valueOf(e.bgpx), String.valueOf(e.bp.size()),
                            String.valueOf(sr), String.valueOf(k), String.valueOf(cov), String.valueOf(db),
                            String.valueOf(n), String.valueOf(!sib.isEmpty()), String.valueOf(!sibNum.isEmpty()),
                            "\"" + String.join(" ", sib) + "\""));
                }
                if (keptInQuery > 0) queriesWithKept++;
                if (keptInQuery == 1) { singleBgpQueries++; if (lastCovered) singleBgpCovered++; }
            }
        } finally {
            executor.shutdownNow();
        }

        Collections.sort(btpCounts);
        int ge256 = 0, ge512 = 0, le32 = 0;
        for (int n : btpCounts) { if (n >= 256) ge256++; if (n >= 512) ge512++; if (n <= 32) le32++; }
        int median = btpCounts.isEmpty() ? 0 : btpCounts.get(btpCounts.size() / 2);

        try (PrintStream md = new PrintStream(new FileOutputStream("./AT_RISK.md"))) {
            md.println("# At-risk-of-waiting analysis (real-world BGPs)\n");
            md.println("## Validation against Section 8.3 (paper value in brackets)\n");
            md.println("- query files: " + files.length + " (449); parse errors: " + parseErrors);
            md.println("- BGPs extracted from SERVICE clauses: " + extracted + " (1,556)");
            md.println("- set aside: empty " + empty + " + RDF sources " + rdf + " = " + (empty + rdf) + " (79)");
            md.println("- FX-unsatisfiable: " + unsat + " (1); satisfiability unknown (timeout/error, kept): " + unknownSat);
            md.println("- analysed BGPs: " + kept + " (1,477), from " + queriesWithKept + " queries (408)");
            md.println("- not single-rooted: " + (kept - singleRoot) + " (16)");
            md.println("- covered (single-rooted, k <= 1): " + covered + " " + pct(covered, kept) + " (1,149, 77.8%)");
            md.println("- depth-bounded (k = 0): " + depthBounded + " " + pct(depthBounded, kept) + " (804, 54.4%)");
            md.println("- other single-rooted: " + (singleRoot - covered) + " (312); rdfs:member >= 2: " + member2
                    + " (142); fx:anySlot >= 2: " + anySlot2 + " (38)");
            md.println("- single-BGP queries: " + singleBgpQueries + " (199); of which covered: " + singleBgpCovered + " (161)");
            md.println("\n## BTP distribution (BGPs with known count: " + btpCounts.size() + ")\n");
            md.println("- median " + median + "; <= 32: " + le32 + " " + pct(le32, btpCounts.size())
                    + "; >= 256: " + ge256 + "; >= 512: " + ge512 + "; unknown (timeout/error): " + unknownSat);
            md.println("\n## At risk of waiting (upper bound: actual waiting also depends on document order)\n");
            md.println("- at risk: " + atRisk + " / " + kept + " " + pct(atRisk, kept)
                    + "; among covered: " + atRiskCovered + " / " + covered + " " + pct(atRiskCovered, covered));
            md.println("- with a number-slot sibling (rdf:_n): " + atRiskNum + " " + pct(atRiskNum, kept)
                    + "; among covered: " + atRiskNumCovered);
            md.println("\n### Number-slot cases (inspect n by hand)\n");
            for (String c : numberSlotCases) md.println("- " + c);
        }
        System.out.println(new String(java.nio.file.Files.readAllBytes(new File("./AT_RISK.md").toPath()),
                StandardCharsets.UTF_8));
    }
}