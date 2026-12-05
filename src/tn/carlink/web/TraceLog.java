package tn.carlink.web;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/** Journal circulaire des 300 derniers échanges, consulté par le moniteur réseau. */
public class TraceLog {
    private static final int MAX = 300;
    private final Deque<Trace> entries = new ArrayDeque<>();
    private long nextSeq = 1;
    private int tcpCount;
    private int rmiCount;

    public synchronized void add(Trace t) {
        t.seq = nextSeq++;
        if ("TCP".equals(t.channel)) tcpCount++; else rmiCount++;
        entries.addLast(t);
        while (entries.size() > MAX) entries.removeFirst();
    }

    public synchronized List<Map<String, Object>> after(long seq) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Trace t : entries) if (t.seq > seq) out.add(t.toJson());
        return out;
    }

    public synchronized Map<String, Object> counters() {
        return Json.obj("tcp", tcpCount, "rmi", rmiCount, "last", nextSeq - 1);
    }

    public synchronized void clear() {
        entries.clear();
        tcpCount = 0;
        rmiCount = 0;
    }
}
