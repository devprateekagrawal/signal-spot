package io.local.signalspot;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellInfo;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellSignalStrength;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Signal Spot: live Jio signal readout to find the best place for the phone.
 * Plain words first, real Android/3GPP terms beside them (rsrp, sinr, band, cell).
 */
public class MainActivity extends Activity {
    static final int NA = Integer.MAX_VALUE;
    static final int BG = 0xFF0E0E10, CARD = 0xFF1C1C1E, LABEL = 0xFFF2F2F7, DIM = 0xFF8E8E93;
    static final int GREEN = 0xFF30D158, LIME = 0xFFA4D65E, ORANGE = 0xFFFF9F0A, RED = 0xFFFF453A, BLUE = 0xFF0A84FF;

    TelephonyManager tm;
    final Handler h = new Handler(Looper.getMainLooper());
    TextView ratBig, ratTech, rsrpBig, rsrpWord, rsrpTech, sinrBig, sinrWord, sinrTech,
            pingBig, pingWord, pingTech, cellTech, hint, bestTxt, fiveGTxt;
    View rsrpBar;
    LinearLayout rsrpBarWrap;

    final ArrayDeque<Integer> rsrpHist = new ArrayDeque<>();   // last 10 s
    final ArrayDeque<Boolean> nrHist = new ArrayDeque<>();     // last 60 s
    final ArrayDeque<Double> pingHist = new ArrayDeque<>();    // last 10 pings, -1 = lost
    volatile double lastPing = -2;
    int bestAvg = NA; String bestDesc = "";
    int spotNo = 0;
    int curAvg = NA, curSinr = NA; String curRat = "?", curBand = "", curCell = "";
    boolean running;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);
        tm = getSystemService(TelephonyManager.class);
        setContentView(buildUi());
        String[] need = {Manifest.permission.READ_PHONE_STATE, Manifest.permission.ACCESS_FINE_LOCATION};
        for (String p : need) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) { requestPermissions(need, 1); break; }
    }

    @Override protected void onResume() { super.onResume(); running = true; h.post(tick); startPinger(); }
    @Override protected void onPause() { super.onPause(); running = false; h.removeCallbacks(tick); }

    // ---------- UI ----------
    TextView tv(float sp, int color, boolean mono, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(sp); t.setTextColor(color);
        if (mono) t.setTypeface(Typeface.MONOSPACE);
        if (bold) t.setTypeface(mono ? Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) : Typeface.DEFAULT_BOLD);
        return t;
    }
    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
    LinearLayout card(LinearLayout parent, String title, String explain) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(14));
        GradientDrawable g = new GradientDrawable(); g.setColor(CARD); g.setCornerRadius(dp(16));
        c.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10); parent.addView(c, lp);
        TextView t = tv(13, DIM, false, true); t.setText(title.toUpperCase(Locale.ROOT)); c.addView(t);
        if (explain != null) { TextView e = tv(12, DIM, false, false); e.setText(explain); c.addView(e); }
        return c;
    }
    LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.BOTTOM); parent.addView(r); return r;
    }

    View buildUi() {
        ScrollView sv = new ScrollView(this); sv.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(24)); sv.addView(root);

        TextView title = tv(26, LABEL, false, true); title.setText("Signal Spot"); root.addView(title);
        TextView sub = tv(13, DIM, false, false);
        sub.setText("Walk slowly. Hold the phone still ~15 s at each place. Bigger bar = better spot.");
        root.addView(sub);

        LinearLayout c1 = card(root, "Network", "5G is faster than 4G. Try to find a place where it stays on 5G.");
        ratBig = tv(34, LABEL, false, true); c1.addView(ratBig);
        ratTech = tv(12, DIM, true, false); c1.addView(ratTech);
        fiveGTxt = tv(13, LABEL, false, false); c1.addView(fiveGTxt);

        LinearLayout c2 = card(root, "Signal strength", "How loud the tower is here. Closer to 0 is better: -80 great, -100 ok, -110 bad.");
        LinearLayout r2 = row(c2);
        rsrpBig = tv(48, LABEL, false, true); r2.addView(rsrpBig);
        rsrpWord = tv(20, LABEL, false, true); rsrpWord.setPadding(dp(12), 0, 0, dp(10)); r2.addView(rsrpWord);
        rsrpBarWrap = new LinearLayout(this);
        GradientDrawable track = new GradientDrawable(); track.setColor(0xFF2C2C2E); track.setCornerRadius(dp(6));
        rsrpBarWrap.setBackground(track);
        c2.addView(rsrpBarWrap, new LinearLayout.LayoutParams(-1, dp(12)));
        rsrpBar = new View(this); rsrpBarWrap.addView(rsrpBar, new LinearLayout.LayoutParams(0, -1));
        rsrpTech = tv(12, DIM, true, false); rsrpTech.setPadding(0, dp(6), 0, 0); c2.addView(rsrpTech);

        LinearLayout c3 = card(root, "Signal quality", "How clean the signal is (less noise). Higher is better: 13+ great, 5+ ok, under 3 bad.");
        LinearLayout r3 = row(c3);
        sinrBig = tv(40, LABEL, false, true); r3.addView(sinrBig);
        sinrWord = tv(18, LABEL, false, true); sinrWord.setPadding(dp(12), 0, 0, dp(8)); r3.addView(sinrWord);
        sinrTech = tv(12, DIM, true, false); c3.addView(sinrTech);

        LinearLayout c4 = card(root, "Internet test", "Time for a tiny message to reach Google and back. Lower is better: under 80 ms good.");
        LinearLayout r4 = row(c4);
        pingBig = tv(40, LABEL, false, true); r4.addView(pingBig);
        pingWord = tv(18, LABEL, false, true); pingWord.setPadding(dp(12), 0, 0, dp(8)); r4.addView(pingWord);
        pingTech = tv(12, DIM, true, false); c4.addView(pingTech);

        LinearLayout c5 = card(root, "Tower", "Which tower and frequency the phone is using.");
        cellTech = tv(13, LABEL, true, false); c5.addView(cellTech);
        hint = tv(12, ORANGE, false, false); c5.addView(hint);

        LinearLayout c6 = card(root, "Best so far", "Best 10-second average strength since you opened the app.");
        bestTxt = tv(16, GREEN, false, true); c6.addView(bestTxt);

        LinearLayout c7 = card(root, "Saved spots", "Type a name for where you are standing, then tap Save. Spots stay saved on this phone. Long-press a spot to delete it.");
        nameBox = new EditText(this);
        nameBox.setHint("Spot name, e.g. Bedroom window");
        nameBox.setHintTextColor(DIM); nameBox.setTextColor(LABEL); nameBox.setTextSize(16);
        nameBox.setSingleLine(true);
        nameBox.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        nameBox.setImeOptions(EditorInfo.IME_ACTION_DONE);
        nameBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable nb = new GradientDrawable(); nb.setColor(0xFF2C2C2E); nb.setCornerRadius(dp(12));
        nameBox.setBackground(nb);
        nameBox.setOnEditorActionListener((v, id, ev) -> { if (id == EditorInfo.IME_ACTION_DONE) { saveSpot(); return true; } return false; });
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2); nlp.topMargin = dp(10);
        c7.addView(nameBox, nlp);

        Button save = new Button(this); save.setText("Save this spot"); save.setAllCaps(false);
        save.setTextColor(Color.WHITE); save.setTextSize(17);
        GradientDrawable bb = new GradientDrawable(); bb.setColor(BLUE); bb.setCornerRadius(dp(14)); save.setBackground(bb);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, dp(52)); blp.topMargin = dp(8);
        c7.addView(save, blp);
        save.setOnClickListener(v -> saveSpot());

        spotsList = new LinearLayout(this); spotsList.setOrientation(LinearLayout.VERTICAL);
        c7.addView(spotsList);
        clearBtn = tv(14, RED, false, false); clearBtn.setText("Clear all spots");
        clearBtn.setPadding(0, dp(12), 0, 0);
        clearBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("Delete all " + spots.size() + " saved spots?")
                .setPositiveButton("Delete", (d, w) -> { spots.clear(); storeSpots(); renderSpots(); })
                .setNegativeButton("Cancel", null).show());
        c7.addView(clearBtn);
        loadSpots();
        renderSpots();

        LinearLayout c8 = card(root, "Words", null);
        TextView gl = tv(12, DIM, false, false);
        gl.setText("NR = 5G radio.  LTE = 4G radio.  NSA = 5G riding on a 4G link.\n"
                + "rsrp (dBm) = signal strength from the tower.\n"
                + "sinr / rssnr (dB) = signal vs noise, i.e. quality.\n"
                + "band = frequency group (n78, B40, B3, B5...).  cell / ci / nci = tower sector ID.\n"
                + "ping = round trip to 8.8.8.8 (Google DNS).");
        c8.addView(gl);

        TextView credit = tv(12, DIM, false, false);
        credit.setGravity(Gravity.CENTER);
        credit.setPadding(0, dp(18), 0, 0);
        credit.setText("Signal Spot by Prateek Agrawal\ngithub.com/devprateekagrawal/signal-spot · MIT License");
        credit.setOnClickListener(v -> {
            try { startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://github.com/devprateekagrawal/signal-spot"))); } catch (Exception ignored) {}
        });
        root.addView(credit);
        return sv;
    }

    // ---------- data ----------
    final Runnable tick = new Runnable() { @Override public void run() { if (!running) return; try { update(); } catch (Throwable t) { hint.setText("error: " + t); } h.postDelayed(this, 1000); } };

    static boolean ok(int v) { return v != NA && v != Integer.MIN_VALUE; }

    void update() {
        int type = TelephonyManager.NETWORK_TYPE_UNKNOWN;
        try { type = tm.getDataNetworkType(); } catch (SecurityException ignored) {}
        int lteRsrp = NA, lteSnr = NA, nrRsrp = NA, nrSinr = NA;
        SignalStrength ss = tm.getSignalStrength();
        if (ss != null) for (CellSignalStrength c : ss.getCellSignalStrengths()) {
            if (c instanceof CellSignalStrengthLte) {
                CellSignalStrengthLte l = (CellSignalStrengthLte) c;
                if (ok(l.getRsrp())) lteRsrp = l.getRsrp();
                if (ok(l.getRssnr())) lteSnr = l.getRssnr();
            } else if (c instanceof CellSignalStrengthNr) {
                CellSignalStrengthNr n = (CellSignalStrengthNr) c;
                if (ok(n.getSsRsrp())) nrRsrp = n.getSsRsrp();
                if (ok(n.getSsSinr())) nrSinr = n.getSsSinr();
            }
        }
        boolean sa = type == TelephonyManager.NETWORK_TYPE_NR;
        boolean nsa = !sa && type == TelephonyManager.NETWORK_TYPE_LTE && ok(nrRsrp);
        boolean on5g = sa || nsa;
        String word; String tech;
        if (sa) { word = "5G"; tech = "NETWORK_TYPE_NR (5G SA)"; }
        else if (nsa) { word = "5G"; tech = "LTE + NR (5G NSA)"; }
        else if (type == TelephonyManager.NETWORK_TYPE_LTE) { word = "4G"; tech = "NETWORK_TYPE_LTE"; }
        else if (type == TelephonyManager.NETWORK_TYPE_UNKNOWN) { word = "No data"; tech = "NETWORK_TYPE_UNKNOWN"; }
        else { word = "3G/2G"; tech = "network type " + type; }
        ratBig.setText(word); ratBig.setTextColor(on5g ? GREEN : type == TelephonyManager.NETWORK_TYPE_LTE ? ORANGE : RED);
        ratTech.setText(tech);
        curRat = word;

        push(nrHist, on5g, 60);
        int n5 = 0; for (Boolean x : nrHist) if (x) n5++;
        fiveGTxt.setText("On 5G " + (100 * n5 / nrHist.size()) + "% of the last " + nrHist.size() + " s");

        int rsrp = on5g && ok(nrRsrp) ? nrRsrp : ok(lteRsrp) ? lteRsrp : nrRsrp;
        int sinr = on5g && ok(nrSinr) ? nrSinr : ok(lteSnr) ? lteSnr : nrSinr;
        String which = on5g && ok(nrRsrp) ? "NR ssRsrp" : "LTE rsrp";

        if (ok(rsrp)) push(rsrpHist, rsrp, 10); else rsrpHist.clear();
        int avg = NA;
        if (!rsrpHist.isEmpty()) { int s = 0; for (int x : rsrpHist) s += x; avg = Math.round((float) s / rsrpHist.size()); }
        curAvg = avg; curSinr = sinr;
        if (ok(rsrp)) {
            rsrpBig.setText(String.valueOf(avg));
            int col = rsrpColor(avg); rsrpBig.setTextColor(col); rsrpWord.setTextColor(col);
            rsrpWord.setText(avg >= -90 ? "Great" : avg >= -100 ? "Good" : avg >= -110 ? "Weak" : "Bad");
            float frac = Math.max(0.03f, Math.min(1f, (avg + 125) / 50f));   // -125..-75
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) rsrpBar.getLayoutParams();
            lp.weight = frac; rsrpBar.setLayoutParams(lp); rsrpBarWrap.setWeightSum(1f);
            GradientDrawable g = new GradientDrawable(); g.setColor(col); g.setCornerRadius(dp(6)); rsrpBar.setBackground(g);
            rsrpTech.setText(which + " = " + rsrp + " dBm now · 10 s avg " + avg
                    + (ok(lteRsrp) && ok(nrRsrp) ? "  (LTE " + lteRsrp + " / NR " + nrRsrp + ")" : ""));
        } else {
            rsrpBig.setText("--"); rsrpWord.setText("No signal"); rsrpWord.setTextColor(RED); rsrpTech.setText("rsrp not reported");
        }
        if (ok(sinr)) {
            sinrBig.setText(String.valueOf(sinr));
            int col = sinr >= 13 ? GREEN : sinr >= 5 ? LIME : sinr >= 3 ? ORANGE : RED;
            sinrBig.setTextColor(col); sinrWord.setTextColor(col);
            sinrWord.setText(sinr >= 13 ? "Clean" : sinr >= 5 ? "OK" : sinr >= 3 ? "Noisy" : "Very noisy");
            sinrTech.setText((on5g && ok(nrSinr) ? "NR ssSinr" : "LTE rssnr") + " = " + sinr + " dB");
        } else { sinrBig.setText("--"); sinrWord.setText(""); sinrTech.setText("sinr not reported"); }

        // ping
        double p = lastPing;
        int lost = 0; double sum = 0; int got = 0;
        for (double x : pingHist) { if (x < 0) lost++; else { sum += x; got++; } }
        if (p == -2) { pingBig.setText("…"); pingWord.setText(""); pingTech.setText("ping 8.8.8.8 starting"); }
        else if (p < 0) { pingBig.setText("lost"); pingBig.setTextColor(RED); pingWord.setText(""); }
        else {
            pingBig.setText(Math.round(p) + " ms");
            int col = p < 80 ? GREEN : p < 200 ? ORANGE : RED;
            pingBig.setTextColor(col); pingWord.setTextColor(col);
            pingWord.setText(p < 80 ? "Fast" : p < 200 ? "Slow" : "Very slow");
        }
        if (!pingHist.isEmpty())
            pingTech.setText("ping 8.8.8.8 · last " + pingHist.size() + ": avg " + (got > 0 ? Math.round(sum / got) + " ms" : "-")
                    + " · lost " + lost + "/" + pingHist.size());

        // cell / band (needs Location ON)
        String cellLine = null;
        try {
            List<CellInfo> cells = tm.getAllCellInfo();
            if (cells != null) for (CellInfo ci : cells) {
                if (!ci.isRegistered()) continue;
                if (ci instanceof CellInfoNr) {
                    CellIdentityNr id = (CellIdentityNr) ((CellInfoNr) ci).getCellIdentity();
                    curBand = bands("n", id.getBands()); curCell = String.valueOf(id.getNci());
                    cellLine = "5G band " + curBand + " · nci " + id.getNci() + " · nrarfcn " + id.getNrarfcn() + " · pci " + id.getPci();
                } else if (ci instanceof CellInfoLte) {
                    CellIdentityLte id = ((CellInfoLte) ci).getCellIdentity();
                    String bLte = bands("B", id.getBands());
                    String l = "4G band " + bLte + " · ci " + id.getCi() + " · earfcn " + id.getEarfcn() + " · pci " + id.getPci();
                    if (cellLine == null) { cellLine = l; curBand = bLte; curCell = String.valueOf(id.getCi()); }
                    else cellLine += "\n" + l;
                }
            }
        } catch (SecurityException ignored) {}
        boolean locOn = false;
        try { locOn = getSystemService(LocationManager.class).isLocationEnabled(); } catch (Throwable ignored) {}
        if (cellLine != null) { cellTech.setText(cellLine); hint.setText(""); }
        else {
            cellTech.setText("band / cell hidden");
            hint.setText(locOn ? "Allow Location for Signal Spot to see the tower." : "Turn Location ON (quick settings) to see band and tower. Turn it off again after.");
        }

        // best
        if (ok(avg) && rsrpHist.size() >= 8 && (bestAvg == NA || avg > bestAvg)) {
            bestAvg = avg;
            bestDesc = avg + " dBm on " + word + (curBand.isEmpty() ? "" : " " + curBand) + " at " + now();
        }
        bestTxt.setText(bestAvg == NA ? "Hold still ~10 s…" : bestDesc
                + (ok(avg) && bestAvg - avg <= 2 ? "\n← you are at (or near) the best spot" : "\nnow " + (ok(avg) ? (avg - bestAvg) + " dB below best" : "no signal")));
    }

    static String bands(String pre, int[] b) {
        if (b == null || b.length == 0) return "?";
        StringBuilder s = new StringBuilder();
        for (int x : b) { if (s.length() > 0) s.append(","); s.append(pre).append(x); }
        return s.toString();
    }
    static int rsrpColor(int v) { return v >= -90 ? GREEN : v >= -100 ? LIME : v >= -110 ? ORANGE : RED; }
    static String now() { return new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()); }
    static <T> void push(ArrayDeque<T> q, T v, int max) { q.addLast(v); while (q.size() > max) q.removeFirst(); }

    // ---------- saved spots (kept in SharedPreferences) ----------
    static final class Spot {
        int no; String when, name, rat, band; int rsrp, sinr, ping, lost;
        String encode() {
            return no + "\t" + when + "\t" + name.replace('\t', ' ').replace('\n', ' ') + "\t" + rat + "\t" + band
                    + "\t" + rsrp + "\t" + sinr + "\t" + ping + "\t" + lost;
        }
        static Spot decode(String s) {
            String[] f = s.split("\t", -1);
            if (f.length < 9) return null;
            try {
                Spot p = new Spot();
                p.no = Integer.parseInt(f[0]); p.when = f[1]; p.name = f[2]; p.rat = f[3]; p.band = f[4];
                p.rsrp = Integer.parseInt(f[5]); p.sinr = Integer.parseInt(f[6]);
                p.ping = Integer.parseInt(f[7]); p.lost = Integer.parseInt(f[8]);
                return p;
            } catch (NumberFormatException e) { return null; }
        }
        /** Higher is better: strength first, then quality, then lower ping. */
        long score() {
            long r = ok(rsrp) ? rsrp + 200 : 0, q = ok(sinr) ? sinr + 50 : 0, pg = ok(ping) ? Math.max(0, 9999 - ping) : 0;
            return r * 1_000_000L + q * 10_000L + pg;
        }
    }

    final ArrayList<Spot> spots = new ArrayList<>();
    EditText nameBox; LinearLayout spotsList; TextView clearBtn;

    SharedPreferences prefs() { return getSharedPreferences("spots", MODE_PRIVATE); }
    void loadSpots() {
        spots.clear();
        String all = prefs().getString("list", "");
        for (String line : all.split("\n")) { Spot p = Spot.decode(line); if (p != null) spots.add(p); }
        spotNo = prefs().getInt("next", spots.size());
    }
    void storeSpots() {
        StringBuilder b = new StringBuilder();
        for (Spot p : spots) { if (b.length() > 0) b.append('\n'); b.append(p.encode()); }
        if (spots.isEmpty()) spotNo = 0;
        prefs().edit().putString("list", b.toString()).putInt("next", spotNo).apply();
    }

    void saveSpot() {
        spotNo++;
        double sum = 0; int got = 0, lost = 0;
        for (double x : pingHist) { if (x < 0) lost++; else { sum += x; got++; } }
        Spot p = new Spot();
        p.no = spotNo;
        p.when = new SimpleDateFormat("d MMM HH:mm", Locale.ROOT).format(new Date());
        String typed = nameBox.getText().toString().trim();
        p.name = typed.isEmpty() ? "Spot " + spotNo : typed;
        p.rat = curRat; p.band = curBand;
        p.rsrp = curAvg; p.sinr = curSinr; p.ping = got > 0 ? (int) Math.round(sum / got) : NA; p.lost = lost;
        spots.add(p);
        storeSpots();
        renderSpots();
        nameBox.setText("");
        nameBox.clearFocus();
        InputMethodManager im = getSystemService(InputMethodManager.class);
        if (im != null) im.hideSoftInputFromWindow(nameBox.getWindowToken(), 0);
        Toast.makeText(this, "Saved: " + p.name, Toast.LENGTH_SHORT).show();
    }

    void renderSpots() {
        spotsList.removeAllViews();
        clearBtn.setVisibility(spots.isEmpty() ? View.GONE : View.VISIBLE);
        if (spots.isEmpty()) {
            TextView none = tv(13, DIM, false, false); none.setText("No spots yet."); none.setPadding(0, dp(10), 0, 0);
            spotsList.addView(none); return;
        }
        Spot best = null;
        for (Spot p : spots) if (best == null || p.score() > best.score()) best = p;
        for (int i = spots.size() - 1; i >= 0; i--) {              // newest first
            final Spot p = spots.get(i);
            boolean isBest = p == best && spots.size() > 1 && ok(p.rsrp);
            LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            GradientDrawable g = new GradientDrawable(); g.setCornerRadius(dp(12));
            g.setColor(isBest ? 0xFF16341F : 0xFF26262A);
            if (isBest) g.setStroke(dp(1), GREEN);
            row.setBackground(g);
            TextView name = tv(16, LABEL, false, true);
            name.setText("#" + p.no + "  " + p.name + (isBest ? "   ★ best" : ""));
            if (isBest) name.setTextColor(GREEN);
            row.addView(name);
            TextView plain = tv(13, ok(p.rsrp) ? rsrpColor(p.rsrp) : RED, false, false);
            plain.setText(ok(p.rsrp) ? (p.rsrp >= -90 ? "Great" : p.rsrp >= -100 ? "Good" : p.rsrp >= -110 ? "Weak" : "Bad") + " signal on " + p.rat
                    : "No signal");
            row.addView(plain);
            TextView tech = tv(12, DIM, true, false);
            tech.setText(p.when + " · " + p.rat + (p.band.isEmpty() ? "" : " " + p.band)
                    + " · rsrp " + (ok(p.rsrp) ? p.rsrp : "--") + " · sinr " + (ok(p.sinr) ? p.sinr : "--")
                    + " · ping " + (ok(p.ping) ? p.ping + " ms" : "--") + (p.lost > 0 ? " (" + p.lost + " lost)" : ""));
            row.addView(tech);
            row.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setMessage("Delete \"" + p.name + "\"?")
                        .setPositiveButton("Delete", (d, w) -> { spots.remove(p); storeSpots(); renderSpots(); })
                        .setNegativeButton("Cancel", null).show();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(8);
            spotsList.addView(row, lp);
        }
    }

    Thread pinger;
    void startPinger() {
        if (pinger != null && pinger.isAlive()) return;
        pinger = new Thread(() -> {
            while (running) {
                double ms = -1;
                try {
                    Process pr = Runtime.getRuntime().exec(new String[]{"/system/bin/ping", "-c", "1", "-W", "2", "8.8.8.8"});
                    BufferedReader r = new BufferedReader(new InputStreamReader(pr.getInputStream()));
                    String ln;
                    while ((ln = r.readLine()) != null) {
                        int i = ln.indexOf("time=");
                        if (i >= 0) { String t = ln.substring(i + 5).split(" ")[0]; ms = Double.parseDouble(t); }
                    }
                    pr.waitFor();
                } catch (Exception ignored) {}
                final double v = ms;
                h.post(() -> { lastPing = v; push(pingHist, v, 10); });
                try { Thread.sleep(1500); } catch (InterruptedException e) { return; }
            }
        }, "pinger");
        pinger.start();
    }
}
