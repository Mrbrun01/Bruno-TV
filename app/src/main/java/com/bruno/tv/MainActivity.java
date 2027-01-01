package com.bruno.tv;

import android.app.Activity;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.ConsumerIrManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.Window;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import com.bruno.tv.net.AndroidTv;
import com.bruno.tv.net.Infrared;
import com.bruno.tv.net.Key;
import com.bruno.tv.net.LgTv;
import com.bruno.tv.net.RokuTv;
import com.bruno.tv.net.SamsungTv;
import com.bruno.tv.net.Scanner;
import com.bruno.tv.net.Tv;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;

public class MainActivity extends Activity implements Tv.Host {
    private static final String[] STYLES = {"Naranja", "Verde", "Rojo", "Rosa", "Amarillo", "Azul", "Morado", "Turquesa"};
    private static final int[] LIGHT_COLORS = {-1545728, -15564229, -3790808, -4056997, -874240, -15374912, -9816615, -16745334};
    private static final int[] DARK_COLORS = {-26051, -14756000, -38042, -33876, -10929, -10180353, -5005825, -11675160};
    private static final String[] MODES = {"Sistema", "Claro", "Oscuro"};
    private static final String LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK";

    // Estáticos: la conexión sobrevive al cambiar de tema.
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static Tv tv;
    private static int irBrand = -1;
    private static String state = "Sin tele conectada";
    private static MainActivity current;

    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean dark;
    private int accent, accentText, bg, card, grey, onAccent, text;
    private TextView subtitle;

    private SharedPreferences prefs() {
        return getSharedPreferences("tema", 0);
    }

    private SharedPreferences tvs() {
        return getSharedPreferences("teles", 0);
    }

    // ---- Tema (igual que en Bruno Music) ----

    private boolean wantsDark(Configuration c) {
        int mode = prefs().getInt("mode", 0);
        return mode != 0 ? mode == 2 : (c.uiMode & 48) == 32;
    }

    private static int mix(int a, int b, float t) {
        return Color.rgb((int) (Color.red(a) * t + Color.red(b) * (1 - t)),
                (int) (Color.green(a) * t + Color.green(b) * (1 - t)),
                (int) (Color.blue(a) * t + Color.blue(b) * (1 - t)));
    }

    private int style() {
        int style = prefs().getInt("style", 0);
        return style < 0 || style >= STYLES.length ? 0 : style;
    }

    private void colors() {
        int style = style();
        dark = wantsDark(getResources().getConfiguration());
        accent = (dark ? DARK_COLORS : LIGHT_COLORS)[style];
        bg = mix(accent, dark ? -15790320 : -1, 0.04f);
        card = mix(accent, dark ? -14737630 : -723723, 0.09f);
        text = dark ? -1 : -15263974;
        grey = dark ? -5658192 : -10066322;
        accentText = dark ? accent : mix(accent, -16777216, style == 4 ? 0.55f : 0.85f);
        onAccent = dark || style == 4 ? -15658735 : -1;
    }

    @Override
    protected void onCreate(Bundle saved) {
        colors();
        setTheme(dark ? R.style.App : R.style.AppLight);
        super.onCreate(saved);
        current = this;
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        // Iconos oscuros en las barras con fondo claro.
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        LinearLayout screen = column();
        screen.setFitsSystemWindows(true);
        screen.setBackgroundColor(bg);

        LinearLayout top = row();
        top.setPadding(dp(16), dp(16), dp(16), dp(8));
        LinearLayout titles = column();
        TextView heading = label(28, text);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setText("Bruno TV");
        subtitle = label(13, grey);
        subtitle.setText(state);
        titles.addView(heading);
        titles.addView(subtitle);
        top.addView(titles, weight());
        top.addView(icon(R.drawable.ic_palette, card, accentText, "Tema", this::themeMenu),
                new LinearLayout.LayoutParams(dp(44), dp(44)));
        screen.addView(top);

        HorizontalScrollView chips = new HorizontalScrollView(this);
        chips.setHorizontalScrollBarEnabled(false);
        LinearLayout header = row();
        header.setPadding(dp(16), dp(4), dp(8), dp(8));
        chip(header, "Buscar teles", true, this::search);
        chip(header, "Mis teles", false, this::savedMenu);
        chip(header, "Añadir por IP", false, this::addByAddress);
        chip(header, "Infrarrojos", false, this::infraredMenu);
        chips.addView(header);
        screen.addView(chips);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(remote());
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(screen);

        if (tv == null && irBrand < 0 && saved == null) {
            String last = tvs().getString("last", null);
            if (last != null) use(last);
        }
    }

    // ---- El mando ----

    private View remote() {
        LinearLayout box = column();
        box.setPadding(dp(16), dp(4), dp(16), dp(16));

        LinearLayout first = row();
        first.setGravity(17);
        button(first, R.drawable.ic_power, Key.POWER, "Encender o apagar", accent, onAccent);
        button(first, R.drawable.ic_mute, Key.MUTE, "Silenciar", card, text);
        button(first, R.drawable.ic_home, Key.HOME, "Inicio", card, text);
        button(first, R.drawable.ic_menu, Key.MENU, "Menú", card, text);
        box.addView(first);

        LinearLayout pad = panel(box);
        LinearLayout up = centered(pad);
        button(up, R.drawable.ic_up, Key.UP, "Arriba", bg, text);
        LinearLayout middle = centered(pad);
        button(middle, R.drawable.ic_left, Key.LEFT, "Izquierda", bg, text);
        TextView ok = pill("OK", true);
        ok.setTypeface(Typeface.DEFAULT_BOLD);
        press(ok, Key.OK);
        add(middle, ok, 76);
        button(middle, R.drawable.ic_right, Key.RIGHT, "Derecha", bg, text);
        LinearLayout down = centered(pad);
        button(down, R.drawable.ic_back, Key.BACK, "Atrás", bg, text);
        button(down, R.drawable.ic_down, Key.DOWN, "Abajo", bg, text);
        View gap = new View(this);
        add(down, gap, 64);

        LinearLayout levels = panel(box);
        LinearLayout volume = centered(levels);
        word(volume, "Vol −", Key.VOL_DOWN);
        word(volume, "Vol +", Key.VOL_UP);
        LinearLayout channel = centered(levels);
        word(channel, "Canal −", Key.CH_DOWN);
        word(channel, "Canal +", Key.CH_UP);

        LinearLayout media = row();
        media.setGravity(17);
        button(media, R.drawable.ic_rewind, Key.REWIND, "Rebobinar", card, text);
        button(media, R.drawable.ic_play, Key.PLAY, "Reproducir", card, text);
        button(media, R.drawable.ic_pause, Key.PAUSE, "Pausa", card, text);
        button(media, R.drawable.ic_forward, Key.FORWARD, "Avanzar", card, text);
        box.addView(media);

        LinearLayout numbers = panel(box);
        Key[][] keys = {{Key.N1, Key.N2, Key.N3}, {Key.N4, Key.N5, Key.N6}, {Key.N7, Key.N8, Key.N9}, {Key.N0}};
        for (Key[] line : keys) {
            LinearLayout l = centered(numbers);
            for (Key k : line) word(l, k.name().substring(1), k);
        }
        return box;
    }

    private LinearLayout panel(LinearLayout parent) {
        LinearLayout p = column();
        p.setPadding(dp(8), dp(8), dp(8), dp(8));
        p.setBackground(round(card, 24));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(8), 0, dp(8));
        parent.addView(p, lp);
        return p;
    }

    private LinearLayout centered(LinearLayout parent) {
        LinearLayout l = row();
        l.setGravity(17);
        l.setPadding(0, dp(4), 0, dp(4));
        parent.addView(l);
        return l;
    }

    private void add(LinearLayout bar, View v, int size) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(size), dp(size));
        p.setMargins(dp(8), 0, dp(8), 0);
        bar.addView(v, p);
    }

    private void button(LinearLayout bar, int res, Key key, String name, int background, int tint) {
        ImageButton b = icon(res, background, tint, name, null);
        press(b, key);
        add(bar, b, 64);
    }

    private void word(LinearLayout bar, String s, Key key) {
        TextView t = pill(s, false);
        press(t, key);
        LinearLayout.LayoutParams p = weight();
        p.setMargins(dp(6), 0, dp(6), 0);
        bar.addView(t, p);
    }

    private void press(View v, Key key) {
        v.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            send(key);
        });
    }

    private void send(Key key) {
        if (irBrand >= 0) {
            ConsumerIrManager ir = (ConsumerIrManager) getSystemService(Context.CONSUMER_IR_SERVICE);
            Infrared.Signal s = Infrared.signal(irBrand, key);
            if (s == null) {
                toast("Este botón no está disponible por infrarrojos en esta marca");
            } else {
                ir.transmit(s.frequency, s.pattern);
            }
            return;
        }
        if (tv == null) {
            toast("Primero elige una tele");
            return;
        }
        Tv target = tv;
        IO.execute(() -> {
            try {
                target.send(key);
            } catch (Exception first) {
                // La tele pudo cortar la conexión al quedarse en reposo: un reintento.
                try {
                    target.close();
                    target.connect();
                    target.send(key);
                    status("Conectado");
                } catch (Exception e) {
                    status("Sin conexión");
                    fail(e);
                }
            }
        });
    }

    // ---- Conexiones ----

    private void search() {
        if (!allowed(this::search)) return;
        String own = address();
        if (own == null) {
            toast("Conecta el móvil a la misma WiFi que la tele");
            return;
        }
        status("Buscando teles…");
        new Thread(() -> {
            try {
                List<Scanner.Found> found = Scanner.scan(own);
                main.post(() -> current.showFound(found));
            } catch (InterruptedException ignored) {
            }
        }).start();
    }

    private void showFound(List<Scanner.Found> found) {
        status(found.isEmpty() ? "No se ha encontrado ninguna tele" : "Elige tu tele");
        if (found.isEmpty()) {
            toast("Enciende la tele y usa la misma WiFi, o prueba «Añadir por IP»");
            return;
        }
        String[] names = new String[found.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = Scanner.TYPES[found.get(i).type] + " · " + found.get(i).host;
        }
        menu("Teles encontradas", names, i -> use(found.get(i).type + "|" + found.get(i).host));
    }

    private void addByAddress() {
        menu("¿Qué tele es?", Scanner.TYPES, type -> ask("Dirección IP de la tele", "192.168.1.50",
                InputType.TYPE_CLASS_PHONE, ip -> {
                    if (ip.matches("(\\d{1,3}\\.){3}\\d{1,3}")) use(type + "|" + ip);
                    else if (ip.length() > 0) toast("Esa IP no es válida");
                }, null));
    }

    private void savedMenu() {
        List<String> list = new java.util.ArrayList<>(tvs().getStringSet("list", Collections.emptySet()));
        Collections.sort(list);
        if (list.isEmpty()) {
            toast("Aún no has guardado ninguna tele");
            return;
        }
        String[] names = new String[list.size() + 1];
        for (int i = 0; i < list.size(); i++) {
            String[] p = list.get(i).split("\\|");
            names[i] = Scanner.TYPES[Integer.parseInt(p[0])] + " · " + p[1];
        }
        names[list.size()] = "Olvidar todas las teles";
        menu("Mis teles", names, i -> {
            if (i < list.size()) {
                use(list.get(i));
            } else {
                disconnect();
                tvs().edit().clear().apply();
                status("Sin tele conectada");
            }
        });
    }

    private void infraredMenu() {
        ConsumerIrManager ir = (ConsumerIrManager) getSystemService(Context.CONSUMER_IR_SERVICE);
        if (ir == null || !ir.hasIrEmitter()) {
            toast("Este móvil no tiene emisor de infrarrojos");
            return;
        }
        menu("Infrarrojos: marca de la tele", Infrared.BRANDS, i -> {
            disconnect();
            irBrand = i;
            tvs().edit().putString("last", "ir|" + i).apply();
            status("Infrarrojos · " + Infrared.BRANDS[i]);
        });
    }

    private void disconnect() {
        Tv old = tv;
        tv = null;
        irBrand = -1;
        if (old != null) old.close();
    }

    private void use(String entry) {
        String[] p = entry.split("\\|");
        if (p[0].equals("ir")) {
            irBrand = Integer.parseInt(p[1]);
            status("Infrarrojos · " + Infrared.BRANDS[irBrand]);
            return;
        }
        if (!allowed(() -> use(entry))) return;
        int type = Integer.parseInt(p[0]);
        String host = p[1];
        String name = Scanner.TYPES[type] + " · " + host;
        disconnect();
        status("Conectando con " + host + "…");
        IO.execute(() -> {
            try {
                Tv next = type == 0 ? new AndroidTv(host, identity(), this)
                        : type == 1 ? new SamsungTv(host, this)
                        : type == 2 ? new LgTv(host, this)
                        : new RokuTv(host);
                next.connect();
                tv = next;
                java.util.Set<String> list = new java.util.HashSet<>(
                        tvs().getStringSet("list", Collections.emptySet()));
                list.add(entry);
                tvs().edit().putStringSet("list", list).putString("last", entry).apply();
                status(name);
            } catch (Exception e) {
                status("No se pudo conectar con " + host);
                fail(e);
            }
        });
    }

    /** Android 17 pide permiso para hablar con aparatos de la red local. */
    private Runnable pending;

    private boolean allowed(Runnable then) {
        if (Build.VERSION.SDK_INT < 37
                || checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        pending = then;
        requestPermissions(new String[]{LOCAL_NETWORK}, 1);
        return false;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        Runnable next = pending;
        pending = null;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED && next != null) {
            next.run();
        } else if (results.length > 0) {
            toast("Sin ese permiso no se puede encontrar la tele");
        }
    }

    private static String address() {
        try {
            String other = null;
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        if (n.getName().startsWith("wlan")) return a.getHostAddress();
                        if (!n.getName().startsWith("rmnet")) other = a.getHostAddress();
                    }
                }
            }
            return other;
        } catch (Exception e) {
            return null;
        }
    }

    /** Certificado propio del móvil, que Android TV recuerda al emparejar. */
    private static KeyManager[] identity() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias("brunotv")) {
            KeyPairGenerator g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore");
            AlgorithmParameterSpec spec = new KeyGenParameterSpec.Builder("brunotv",
                    KeyProperties.PURPOSE_SIGN | KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256,
                            KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,
                            KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE,
                            KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1)
                    .build();
            g.initialize(spec);
            g.generateKeyPair();
        }
        KeyManagerFactory f = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        f.init(store, null);
        return f.getKeyManagers();
    }

    // ---- Tv.Host ----

    @Override
    public String load(String key) {
        return tvs().getString(key, null);
    }

    @Override
    public void save(String key, String value) {
        tvs().edit().putString(key, value).apply();
    }

    @Override
    public void status(String message) {
        state = message;
        main.post(() -> {
            if (current != null) current.subtitle.setText(state);
        });
    }

    @Override
    public String askCode() {
        CountDownLatch done = new CountDownLatch(1);
        String[] code = new String[1];
        main.post(() -> current.ask("Escribe el código que sale en la tele", "A1B2C3",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                s -> code[0] = s, done::countDown));
        try {
            done.await();
        } catch (InterruptedException e) {
            return null;
        }
        return code[0];
    }

    private void fail(Exception e) {
        String m = e.getMessage();
        main.post(() -> current.toast(m == null ? "No se pudo conectar" : m));
    }

    // ---- Paneles inferiores (como en Bruno Music) ----

    private Dialog sheet(String title, View content) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = column();
        box.setPadding(dp(12), dp(10), dp(12), dp(16));
        GradientDrawable shape = round(card, 0);
        float r = dp(28);
        shape.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        box.setBackground(shape);
        View handle = new View(this);
        handle.setBackground(round(grey, 3));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hp.gravity = 1;
        box.addView(handle, hp);
        TextView t = label(20, text);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(false);
        t.setMaxLines(3);
        t.setText(title);
        t.setPadding(dp(12), dp(16), dp(12), dp(12));
        box.addView(t);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        box.addView(scroll);
        dialog.setContentView(box);
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.getDecorView().setPadding(0, 0, 0, 0);
        w.setGravity(80);
        w.setLayout(-1, -2);
        dialog.show();
        return dialog;
    }

    private TextView item(String s, int color) {
        TextView t = label(16, color);
        t.setText(s);
        t.setGravity(16);
        t.setPadding(dp(12), dp(14), dp(12), dp(14));
        t.setBackground(ripple(0, 14));
        return t;
    }

    private void menu(String title, String[] options, Consumer<Integer> choice) {
        LinearLayout box = column();
        Dialog[] d = new Dialog[1];
        for (int i = 0; i < options.length; i++) {
            int which = i;
            TextView t = item(options[i], options[i].startsWith("Olvidar") ? dark ? -33934 : -3790808 : text);
            t.setOnClickListener(v -> {
                d[0].dismiss();
                choice.accept(which);
            });
            box.addView(t);
        }
        d[0] = sheet(title, box);
    }

    private void ask(String title, String hint, int type, Consumer<String> done, Runnable closed) {
        LinearLayout box = column();
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setInputType(type);
        input.setHint(hint);
        input.setTextColor(text);
        input.setHintTextColor(grey);
        input.setBackground(round(bg, 16));
        input.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.addView(input);
        LinearLayout buttons = row();
        buttons.setPadding(0, dp(16), 0, 0);
        TextView no = pill("Cancelar", false);
        TextView yes = pill("Aceptar", true);
        buttons.addView(no, weight());
        LinearLayout.LayoutParams p = weight();
        p.leftMargin = dp(10);
        buttons.addView(yes, p);
        box.addView(buttons);
        Dialog d = sheet(title, box);
        no.setOnClickListener(v -> d.dismiss());
        yes.setOnClickListener(v -> {
            done.accept(input.getText().toString().trim());
            d.dismiss();
        });
        if (closed != null) d.setOnDismissListener(x -> closed.run());
    }

    private void themeMenu() {
        LinearLayout box = column();
        Dialog[] d = new Dialog[1];
        int mode = prefs().getInt("mode", 0);
        int style = style();
        TextView a = label(13, grey);
        a.setText("Apariencia");
        a.setPadding(dp(12), 0, 0, dp(8));
        box.addView(a);
        LinearLayout modes = row();
        for (int i = 0; i < MODES.length; i++) {
            int which = i;
            TextView t = pill(MODES[i], i == mode);
            t.setOnClickListener(v -> save("mode", which, d[0]));
            LinearLayout.LayoutParams p = weight();
            p.setMargins(dp(4), 0, dp(4), 0);
            modes.addView(t, p);
        }
        box.addView(modes);
        TextView b = label(13, grey);
        b.setText("Estilo");
        b.setPadding(dp(12), dp(18), 0, dp(4));
        box.addView(b);
        for (int i = 0; i < STYLES.length; i++) {
            int which = i;
            TextView t = item(STYLES[i] + (i == style ? "  ✓" : ""), text);
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor((dark ? DARK_COLORS : LIGHT_COLORS)[i]);
            dot.setBounds(0, 0, dp(26), dp(26));
            t.setCompoundDrawables(dot, null, null, null);
            t.setCompoundDrawablePadding(dp(18));
            t.setOnClickListener(v -> save("style", which, d[0]));
            box.addView(t);
        }
        d[0] = sheet("Tema", box);
    }

    private void save(String key, int value, Dialog d) {
        prefs().edit().putInt(key, value).apply();
        d.dismiss();
        recreate();
    }

    // ---- Icono a juego con el estilo ----

    @Override
    protected void onStop() {
        super.onStop();
        if (isChangingConfigurations()) return;
        int style = style();
        setIcon(style, true);
        for (int i = 0; i < STYLES.length; i++) {
            if (i != style) setIcon(i, false);
        }
    }

    private void setIcon(int i, boolean on) {
        PackageManager pm = getPackageManager();
        ComponentName name = new ComponentName(this, getPackageName() + ".Icon" + i);
        int now = pm.getComponentEnabledSetting(name);
        boolean enabled = now == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                || (now == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && i == 0);
        if (enabled != on) {
            pm.setComponentEnabledSetting(name, on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (wantsDark(c) != dark) recreate();
    }

    // ---- Utilidades ----

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, -2, 1);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(16);
        return l;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private Drawable ripple(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf((grey & 0xFFFFFF) | 0x55000000),
                round(color, radius), round(-1, radius));
    }

    private TextView label(int size, int color) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private TextView pill(String s, boolean main) {
        TextView t = label(15, main ? onAccent : text);
        t.setText(s);
        t.setGravity(17);
        t.setPadding(dp(16), dp(13), dp(16), dp(13));
        t.setBackground(ripple(main ? accent : bg, 40));
        return t;
    }

    private void chip(LinearLayout bar, String s, boolean main, Runnable r) {
        TextView t = pill(s, main);
        if (!main) t.setBackground(ripple(card, 26));
        t.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.rightMargin = dp(8);
        bar.addView(t, p);
    }

    private ImageButton icon(int res, int background, int tint, String name, Runnable r) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(res);
        b.setColorFilter(tint);
        b.setBackground(ripple(background, 40));
        b.setContentDescription(name);
        if (r != null) b.setOnClickListener(v -> r.run());
        return b;
    }
}
