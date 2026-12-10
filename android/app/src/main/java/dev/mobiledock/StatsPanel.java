package dev.mobiledock;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Live PC performance: CPU, GPU, memory, network, disk and the busiest apps. */
final class StatsPanel extends LinearLayout {
    // Apple's system colors: blue, red, purple, green, orange, cyan and pink.
    // Light values are darker than Apple's, so each label reaches 4.5 to 1 on a white card.
    private final int CPU = Ui.DARK ? 0xFF0091FF : 0xFF0076DE, GPU = Ui.DARK ? 0xFFFF4245 : 0xFFED0005,
            RAM = Ui.DARK ? 0xFFDB34F2 : 0xFFC521DB, DOWN = Ui.DARK ? 0xFF30D158 : 0xFF24883D,
            UP = Ui.DARK ? 0xFFFF9230 : 0xFFBE5900, READ = Ui.DARK ? 0xFF3CD3FE : 0xFF00819B,
            WRITE = Ui.DARK ? 0xFFFF375F : 0xFFEC002D;

    private final DockClient client;
    private final Card cpu, gpu, ram, net, disk;
    private final LinearLayout procs;
    private final TextView sensors;
    private boolean active;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            refresh();
            postDelayed(this, 1000);
        }
    };

    /** Title, big value and a graph. A tap shows or hides the detail line, so the graphs lead. */
    private static final class Card extends LinearLayout {
        final TextView value, detail;
        final GraphView graph;

        Card(Context c, String title, int color, GraphView graph) {
            super(c);
            setOrientation(VERTICAL);
            setBackground(Ui.rounded(c, Ui.SURFACE, Ui.RADIUS_L));
            int p = Ui.dp(c, 12);
            setPadding(p, p, p, p);
            // The title and the value share the first line, so the graph gets the rest of the card.
            LinearLayout head = Ui.row(c);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = Ui.strong(c, title, Ui.TYPE_CAPTION, color);
            head.addView(t, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            value = Ui.text(c, "", Ui.TYPE_BODY, Ui.TEXT);
            value.setTypeface(Ui.bold());
            value.setSingleLine(true);
            head.addView(value);
            addView(head);
            detail = Ui.text(c, "", Ui.TYPE_CAPTION, Ui.MUTED);
            detail.setMaxLines(2);  // "Up 176 KB/s" or "Write 1.2 MB/s" wraps instead of ending in "…"
            detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            detail.setVisibility(GONE);
            addView(detail);
            setClickable(true);
            setContentDescription(title + ". Tap for details");
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    detail.setVisibility(detail.getVisibility() == VISIBLE ? GONE : VISIBLE);
                }
            });
            this.graph = graph;
            LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f);
            lp.topMargin = Ui.dp(c, 6);
            addView(graph, lp);
        }
    }

    StatsPanel(Context c, DockClient client) {
        super(c);
        this.client = client;
        setOrientation(VERTICAL);
        cpu = new Card(c, "CPU", CPU, new GraphView(c, 100, CPU));
        gpu = new Card(c, "GPU", GPU, new GraphView(c, 100, GPU));
        ram = new Card(c, "Memory", RAM, new GraphView(c, 100, RAM));
        net = new Card(c, "Network", DOWN, new GraphView(c, 0, DOWN, UP));
        disk = new Card(c, "Disk", READ, new GraphView(c, 0, READ, WRITE));

        // Fan speeds, or a hint on how to get temperatures. Hidden when there is nothing to say.
        sensors = Ui.text(c, "", Ui.TYPE_CAPTION, Ui.MUTED);
        sensors.setSingleLine(true);
        sensors.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sensors.setGravity(Gravity.END);
        sensors.setPadding(Ui.dp(c, 12), 0, 0, 0);
        sensors.setVisibility(GONE);
        // The PC section's switch is the header. The fans sit on their own line above the cards.
        LayoutParams slp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = Ui.dp(c, Ui.SPACE_XS);
        addView(sensors, slp);

        LinearLayout top = Ui.row(c);
        top.addView(cpu, cell(c, 0));
        top.addView(gpu, cell(c, 1));
        top.addView(ram, cell(c, 2));
        addView(top, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = Ui.row(c);
        bottom.addView(net, cell(c, 0));
        bottom.addView(disk, cell(c, 1));
        procs = Ui.column(c);
        procs.setBackground(Ui.rounded(c, Ui.SURFACE, Ui.RADIUS_L));
        int p = Ui.dp(c, 10);
        procs.setPadding(p, p, p, p);
        bottom.addView(procs, cell(c, 2));
        addView(bottom, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private static LayoutParams cell(Context c, int col) {
        return Ui.cell(c, col, 3, LayoutParams.MATCH_PARENT);
    }

    private void showSensors(JSONObject r) {
        JSONArray fans = r.optJSONArray("fans");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; fans != null && i < fans.length(); i++) {
            JSONObject f = fans.optJSONObject(i);
            if (f == null) continue;
            sb.append(sb.length() == 0 ? "Fans   " : "   ·   ").append(f.optString("name")).append(' ')
                    .append(f.optInt("rpm")).append(" rpm");
        }
        if (sb.length() == 0) sb.append(r.optString("sensors_hint", ""));
        sensors.setText(sb.toString());
        sensors.setVisibility(sb.length() == 0 ? GONE : VISIBLE);
    }

    static String bytes(double b) {
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        int u = 0;
        while (b >= 1024 && u < units.length - 1) {
            b /= 1024;
            u++;
        }
        return String.format(Locale.US, b >= 100 || u == 0 ? "%.0f %s" : "%.1f %s", b, units[u]);
    }

    private void show(JSONObject r) {
        double c = r.optDouble("cpu", 0);
        cpu.value.setText(Math.round(c) + "%");
        String mhz = r.has("cpu_mhz") ? String.format(Locale.US, "   %.2f GHz", r.optInt("cpu_mhz") / 1000.0) : "";
        JSONArray cores = r.optJSONArray("cores");
        // The temperature goes first, so a long CPU name cannot push it out of sight.
        String cpuTemp = r.has("cpu_temp") ? String.format(Locale.US, "%.0f °C   ", r.optDouble("cpu_temp")) : "";
        cpu.detail.setText(cpuTemp + r.optString("cpu_name") + (cores != null ? "   " + cores.length() + " threads" : "")
                + mhz);
        showSensors(r);
        cpu.graph.add((float) c);

        if (r.has("gpu")) {
            gpu.setVisibility(VISIBLE);
            double g = r.optDouble("gpu", 0);
            gpu.value.setText(Math.round(g) + "%");
            String vram = r.has("vram_used")
                    ? "   " + bytes(r.optLong("vram_used")) + (r.has("vram_total") ? " / " + bytes(r.optLong("vram_total")) : "")
                    : "";
            String temp = r.has("gpu_temp") ? String.format(Locale.US, "%.0f °C   ", r.optDouble("gpu_temp")) : "";
            gpu.detail.setText(temp + r.optString("gpu_name", "GPU") + vram);
            gpu.graph.add((float) g);
        } else {
            gpu.value.setText("");
            gpu.detail.setText("No GPU counters on this PC");
        }

        long used = r.optLong("ram_used"), total = Math.max(1, r.optLong("ram_total", 1));
        ram.value.setText(Math.round(100.0 * used / total) + "%");
        ram.detail.setText(bytes(used) + " of " + bytes(total) + " in use");
        ram.graph.add(100f * used / total);

        long down = r.optLong("net_down"), up = r.optLong("net_up");
        net.value.setText(bytes(down) + "/s");
        net.detail.setText("Down " + bytes(down) + "/s   Up " + bytes(up) + "/s");
        net.graph.add(down, up);

        long rd = r.optLong("disk_read"), wr = r.optLong("disk_write");
        disk.value.setText(bytes(rd + wr) + "/s");
        disk.detail.setText("Read " + bytes(rd) + "/s   Write " + bytes(wr) + "/s");
        disk.graph.add(rd, wr);

        JSONArray list = r.optJSONArray("procs");
        procs.removeAllViews();
        TextView head = Ui.strong(getContext(), "Busiest apps", Ui.TYPE_LABEL, Ui.TEXT);
        procs.addView(head);
        // Only whole rows: as many as the card has room for, so the last one is never cut in half.
        int rowPx = Ui.text(getContext(), "Ag", Ui.TYPE_CAPTION, Ui.TEXT).getLineHeight() + Ui.dp(getContext(), 3);
        int room = procs.getHeight() - procs.getPaddingTop() - procs.getPaddingBottom() - head.getLineHeight();
        int fit = procs.getHeight() > 0 ? Math.max(1, room / rowPx) : Integer.MAX_VALUE;
        for (int i = 0; list != null && i < list.length() && i < fit; i++) {
            JSONObject p = list.optJSONObject(i);
            if (p == null) continue;
            LinearLayout row = Ui.row(getContext());
            TextView name = Ui.text(getContext(), p.optString("name"), Ui.TYPE_CAPTION, Ui.TEXT);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(name, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            TextView v = Ui.text(getContext(), String.format(Locale.US, "%.0f%%  %s", p.optDouble("cpu"),
                    bytes(p.optLong("mem"))), Ui.TYPE_CAPTION, Ui.MUTED);
            v.setGravity(Gravity.END);
            row.addView(v);
            LayoutParams lp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(getContext(), 3);
            procs.addView(row, lp);
        }
    }

    void refresh() {
        client.request("perf", null, new DockClient.Callback() {
            @Override
            public void done(JSONObject reply) {
                if (active && reply.optBoolean("ok") && reply.has("cpu")) show(reply);
            }
        });
    }

    void setActive(boolean on) {
        active = on;
        removeCallbacks(poll);
        if (on) post(poll);
    }
}
