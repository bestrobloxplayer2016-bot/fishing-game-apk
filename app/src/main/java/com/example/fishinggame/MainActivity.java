package com.example.fishinggame;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public class MainActivity extends Activity {
    private GameView gameView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        gameView = new GameView(this);
        setContentView(gameView);
    }

    @Override
    protected void onResume() {
        super.onResume();
        gameView.resume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        gameView.pause();
    }

    enum Species {
        CLOWNFISH("Clownfish", true, 0f, 100, 25f, 34f, 0xFFFF6D00, 0xFFFFAB40),
        TUNA("Blue Tuna", true, 0f, 220, 40f, 46f, 0xFF0277BD, 0xFF81D4FA),
        GOLDEN_CARP("Golden Carp", true, 0f, 500, 60f, 44f, 0xFFFF8F00, 0xFFFFE57F),
        JELLYFISH("Jellyfish", false, 60f, -50, 10f, 36f, 0xFFAD1457, 0xFFF48FB1),
        OLD_BOOT("Old Boot", false, 60f, -50, 0f, 34f, 0xFF3E2723, 0xFF795548),
        PUFFERFISH("Pufferfish", false, 300f, -150, 5f, 40f, 0xFF9E9D24, 0xFFF0F4C3);

        final String label;
        final boolean safe;
        final float sickSeconds;
        final int points;
        final float hungerGain;
        final float size;
        final int darkColor;
        final int lightColor;

        Species(String l, boolean s, float sec, int pts, float hg, float sz, int dc, int lc) {
            label = l;
            safe = s;
            sickSeconds = sec;
            points = pts;
            hungerGain = hg;
            size = sz;
            darkColor = dc;
            lightColor = lc;
        }
    }

    static class Fish {
        Species type;
        float x, y, speed, phase;
        boolean right;

        Fish(Species t, float x, float y, float sp, boolean r, float ph) {
            type = t;
            this.x = x;
            this.y = y;
            speed = sp;
            right = r;
            phase = ph;
        }
    }

    static class Bubble {
        float x, y, r, speed;
        Bubble(float x, float y, float r, float sp) {
            this.x = x;
            this.y = y;
            this.r = r;
            speed = sp;
        }
    }

    static class GameView extends SurfaceView implements Runnable {
        private Thread thread;
        private volatile boolean playing;
        private final SurfaceHolder holder;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Random rng = new Random();

        private final List<Fish> fishes = new ArrayList<>();
        private final List<Bubble> bubbles = new ArrayList<>();
        private final List<Species> rawBag = new ArrayList<>();
        private final List<Species> cookedBag = new ArrayList<>();

        private int score = 0;
        private float hunger = 85f;
        private float sickTimer = 0f;
        private String sickReason = "";

        private boolean lineCast = false;
        private float bobberX, bobberY, rippleRadius = 0f;
        private Fish hooked = null;

        private boolean cooking = false;
        private float cookProg = 0f;
        private Species cookItem = null;

        private String status = "Tap anywhere in the ocean to cast your line!";
        private long lastMs = System.currentTimeMillis();
        private float time = 0f;

        private final RectF cookBtn = new RectF();
        private final RectF tossBtn = new RectF();
        private final RectF eatBtn = new RectF();

        public GameView(Context ctx) {
            super(ctx);
            holder = getHolder();
        }

        private void playTone(final double freqHz, final int durationMs) {
            new Thread(() -> {
                try {
                    int rate = 22050;
                    int count = (rate * durationMs) / 1000;
                    short[] buf = new short[count];
                    for (int i = 0; i < count; i++) {
                        double env = 1.0 - ((double) i / count);
                        buf[i] = (short) (Math.sin(2.0 * Math.PI * i * freqHz / rate) * 12000 * env);
                    }
                    AudioTrack track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                        .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                        .setBufferSizeInBytes(buf.length * 2)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build();
                    track.write(buf, 0, buf.length);
                    track.play();
                    Thread.sleep(durationMs + 30);
                    track.release();
                } catch (Throwable ignored) {}
            }).start();
        }

        public void resume() {
            playing = true;
            lastMs = System.currentTimeMillis();
            thread = new Thread(this);
            thread.start();
        }

        public void pause() {
            playing = false;
            try {
                if (thread != null) thread.join();
            } catch (InterruptedException ignored) {}
        }

        @Override
        public void run() {
            while (playing) {
                long now = System.currentTimeMillis();
                float dt = Math.min((now - lastMs) / 1000f, 0.1f);
                lastMs = now;
                time += dt;
                update(dt);
                draw();
            }
        }

        private void spawnFish(int w, int h) {
            float top = h * 0.22f;
            float bot = h * 0.82f;
            float span = bot - top;
            int r = rng.nextInt(100);
            Species sp;
            float minD, maxD, baseSp;

            if (r < 28) {
                sp = Species.CLOWNFISH; minD = 0.06f; maxD = 0.34f; baseSp = 115f;
            } else if (r < 52) {
                sp = Species.TUNA; minD = 0.25f; maxD = 0.65f; baseSp = 210f;
            } else if (r < 68) {
                sp = Species.JELLYFISH; minD = 0.22f; maxD = 0.72f; baseSp = 60f;
            } else if (r < 82) {
                sp = Species.PUFFERFISH; minD = 0.55f; maxD = 0.92f; baseSp = 90f;
            } else if (r < 93) {
                sp = Species.GOLDEN_CARP; minD = 0.68f; maxD = 0.95f; baseSp = 160f;
            } else {
                sp = Species.OLD_BOOT; minD = 0.84f; maxD = 0.96f; baseSp = 45f;
            }

            boolean right = rng.nextBoolean();
            float y = top + span * (minD + rng.nextFloat() * (maxD - minD));
            float x = right ? -sp.size * 2.5f : w + sp.size * 2.5f;
            float speed = (baseSp + rng.nextFloat() * 45f) * (right ? 1f : -1f);
            fishes.add(new Fish(sp, x, y, speed, right, rng.nextFloat() * 6.28f));
        }

        private void update(float dt) {
            int w = getWidth();
            int h = getHeight();
            if (w == 0 || h == 0) return;

            float waterTop = h * 0.22f;
            float dockTop = h * 0.82f;

            while (fishes.size() < 11) spawnFish(w, h);
            while (bubbles.size() < 18) {
                bubbles.add(new Bubble(rng.nextFloat() * w, dockTop - rng.nextFloat() * 40f,
                    3f + rng.nextFloat() * 6f, 35f + rng.nextFloat() * 55f));
            }

            Iterator<Bubble> bit = bubbles.iterator();
            while (bit.hasNext()) {
                Bubble b = bit.next();
                b.y -= b.speed * dt;
                b.x += (float) Math.sin(time * 3f + b.y * 0.05f) * 18f * dt;
                if (b.y < waterTop + 8f) bit.remove();
            }

            if (lineCast) {
                rippleRadius += 45f * dt;
                if (rippleRadius > 42f) rippleRadius = 6f;
            }

            if (sickTimer > 0f) {
                sickTimer = Math.max(0f, sickTimer - dt);
                hunger = Math.max(0f, hunger - dt * 3.0f);
                if (sickTimer == 0f) status = "Sickness wore off! You feel healthy again.";
            } else {
                hunger = Math.max(0f, hunger - dt * 1.0f);
            }

            if (cooking && cookItem != null) {
                cookProg += dt * 0.45f;
                if (cookProg >= 1f) {
                    cooking = false;
                    cookProg = 0f;
                    cookedBag.add(cookItem);
                    status = "Cooked " + cookItem.label + " is ready!";
                    playTone(660, 140);
                    cookItem = null;
                }
            }

            Iterator<Fish> it = fishes.iterator();
            while (it.hasNext()) {
                Fish f = it.next();
                if (f == hooked) {
                    f.x = bobberX + (rng.nextFloat() - 0.5f) * 16f;
                    f.y = bobberY + (rng.nextFloat() - 0.5f) * 16f;
                    continue;
                }
                f.x += f.speed * dt;
if (f.type == Species.JELLYFISH) {
f.y += (float) Math.sin(time * 4f + f.phase) * 32f * dt;
}
if ((f.right && f.x > w + f.type.size * 3) || (!f.right && f.x < -f.type.size * 3)) {
it.remove();
continue;
}
if (lineCast && hooked == null) {
if (Math.hypot(f.x - bobberX, f.y - bobberY) < f.type.size + 32f) {
hooked = f;
status = "BITE! Tap water to reel in!";
playTone(880, 130);
}
}
}
}
private void drawFish(Canvas c, Fish f) {
float s = f.type.size;
float dir = f.right ? 1f : -1f;
float wag = (float) Math.sin(time * 10f + f.phase) * 7f;
if (f.type == Species.JELLYFISH) {
paint.setShader(new LinearGradient(f.x, f.y - s, f.x, f.y + s * 0.4f,
f.type.lightColor, f.type.darkColor, Shader.TileMode.CLAMP));
c.drawArc(f.x - s * 0.85f, f.y - s * 0.85f, f.x + s * 0.85f, f.y + s * 0.4f,
180, 180, true, paint);
paint.setShader(null);
paint.setColor(f.type.lightColor);
paint.setStrokeWidth(4f);
for (int t = -2; t <= 2; t++) {
float tx = f.x + t * s * 0.26f;
float wave = (float) Math.sin(time * 6f + t + f.phase) * 9f;
c.drawLine(tx, f.y - s * 0.15f, tx + wave, f.y + s * 0.95f, paint);
}
return;
}
if (f.type == Species.OLD_BOOT) {
paint.setColor(f.type.darkColor);
c.drawRoundRect(f.x - s * 0.45f, f.y - s * 0.7f, f.x + s * 0.25f, f.y + s * 0.45f, 8f, 8f, paint);
paint.setColor(f.type.lightColor);
c.drawRoundRect(f.x - s * 0.45f, f.y + s * 0.05f, f.x + s * 0.85f, f.y + s * 0.5f, 10f, 10f, paint);
return;
}
if (f.type == Species.PUFFERFISH) {
paint.setColor(f.type.darkColor);
paint.setStrokeWidth(4.5f);
for (int i = 0; i < 14; i++) {
double a = i * Math.PI / 7.0 + Math.sin(time * 3f) * 0.05;
c.drawLine(f.x, f.y, f.x + (float) Math.cos(a) * s * 1.15f,
f.y + (float) Math.sin(a) * s * 1.15f, paint);
}
paint.setShader(new RadialGradient(f.x - s * 0.2f, f.y - s * 0.2f, s,
f.type.lightColor, f.type.darkColor, Shader.TileMode.CLAMP));
c.drawCircle(f.x, f.y, s * 0.88f, paint);
paint.setShader(null);
} else {
paint.setColor(f.type.darkColor);
path.reset();
path.moveTo(f.x - dir * s * 0.9f, f.y);
path.lineTo(f.x - dir * s * 1.55f, f.y - s * 0.48f + wag);
path.lineTo(f.x - dir * s * 1.55f, f.y + s * 0.48f + wag);
path.close();
c.drawPath(path, paint);
path.reset();
path.moveTo(f.x - dir * s * 0.2f, f.y - s * 0.45f);
path.lineTo(f.x - dir * s * 0.6f, f.y - s * 0.82f);
path.lineTo(f.x + dir * s * 0.25f, f.y - s * 0.45f);
path.close();
c.drawPath(path, paint);
paint.setShader(new LinearGradient(f.x, f.y - s * 0.55f, f.x, f.y + s * 0.55f,
f.type.lightColor, f.type.darkColor, Shader.TileMode.CLAMP));
c.drawOval(f.x - s * 1.1f, f.y - s * 0.55f, f.x + s * 1.1f, f.y + s * 0.55f, paint);
paint.setShader(null);
if (f.type == Species.CLOWNFISH) {
paint.setColor(Color.WHITE);
c.drawRect(f.x - s * 0.14f, f.y - s * 0.52f, f.x + s * 0.14f, f.y + s * 0.52f, paint);
}
}
paint.setColor(Color.WHITE);
c.drawCircle(f.x + dir * s * 0.52f, f.y - s * 0.14f, 7.5f, paint);
paint.setColor(Color.BLACK);
c.drawCircle(f.x + dir * s * 0.57f, f.y - s * 0.14f, 3.8f, paint);
}
private void draw() {
if (!holder.getSurface().isValid()) return;
Canvas c = holder.lockCanvas();
if (c == null) return;
int w = c.getWidth();
int h = c.getHeight();
float hudH = 115f;
float waterTop = h * 0.22f;
float dockTop = h * 0.82f;
c.save();
if (sickTimer > 0f) {
c.translate((float) Math.sin(time * 7f) * 9f, (float) Math.cos(time * 5f) * 4f);
}
paint.setShader(new LinearGradient(0, hudH, 0, waterTop,
0xFF29B6F6, 0xFFB3E5FC, Shader.TileMode.CLAMP));
c.drawRect(0, hudH, w, waterTop, paint);
paint.setShader(null);
paint.setColor(0xFFFFEE58);
c.drawCircle(w - 110f, hudH + 42f, 36f, paint);
paint.setShader(new LinearGradient(0, waterTop, 0, dockTop,
0xFF039BE5, 0xFF011627, Shader.TileMode.CLAMP));
c.drawRect(0, waterTop, w, dockTop, paint);
paint.setShader(null);
paint.setColor(0xFF1B5E20);
paint.setStrokeWidth(10f);
for (int i = 1; i <= 9; i++) {
float sx = (w / 10f) * i;
float sway = (float) Math.sin(time * 2.5f + i) * 16f;
c.drawLine(sx, dockTop, sx + sway, dockTop - 75f, paint);
}
paint.setColor(Color.argb(95, 225, 245, 254));
for (Bubble b : bubbles) {
c.drawCircle(b.x, b.y, b.r, paint);
}
paint.setColor(Color.argb(85, 255, 255, 255));
paint.setTextSize(22f);
c.drawText("SHALLOW REEF (Clownfish)", 24f, waterTop + 30f, paint);
c.drawText("MID OCEAN (Blue Tuna / Jellyfish)", 24f, waterTop + (dockTop - waterTop) * 0.5f, paint);
c.drawText("DEEP ABYSS (Golden Carp / Pufferfish / Boots)", 24f, dockTop - 16f, paint);
paint.setColor(0xFF3E2723);
c.drawRect(0, dockTop, w, h, paint);
paint.setColor(0xFF5D4037);
c.drawRect(0, dockTop, w, dockTop + 16f, paint);
float rodTipX = w * 0.52f;
float rodTipY = dockTop - 52f;
paint.setColor(0xFFFFCC80);
c.drawCircle(w * 0.45f, dockTop - 36f, 14f, paint);
paint.setColor(0xFFD84315);
c.drawRect(w * 0.44f, dockTop - 22f, w * 0.46f, dockTop, paint);
paint.setColor(0xFF8D6E63);
paint.setStrokeWidth(5f);
c.drawLine(w * 0.46f, dockTop - 16f, rodTipX, rodTipY, paint);
float fireX = w * 0.11f;
float fireY = dockTop + (h - dockTop) * 0.58f;
paint.setColor(0xFFFF5722);
c.drawCircle(fireX, fireY, 30f + (float) Math.sin(time * 15f) * 3f, paint);
paint.setColor(0xFFFFC107);
c.drawCircle(fireX, fireY + 4f, 17f, paint);
paint.setColor(Color.DKGRAY);
c.drawCircle(fireX, fireY - 24f, 28f, paint);
if (cooking && cookItem != null) {
paint.setColor(cookItem.lightColor);
c.drawOval(fireX - 18f, fireY - 34f, fireX + 18f, fireY - 14f, paint);
paint.setColor(Color.BLACK);
c.drawRect(fireX - 42f, fireY - 68f, fireX + 42f, fireY - 54f, paint);
paint.setColor(Color.GREEN);
c.drawRect(fireX - 40f, fireY - 66f, fireX - 40f + 80f * cookProg, fireY - 56f, paint);
}
for (Fish f : fishes) drawFish(c, f);
if (lineCast) {
paint.setColor(Color.WHITE);
paint.setStrokeWidth(3f);
c.drawLine(rodTipX, rodTipY, bobberX, bobberY, paint);
paint.setStyle(Paint.Style.STROKE);
paint.setColor(Color.argb(140, 255, 255, 255));
c.drawCircle(bobberX, bobberY, rippleRadius, paint);
paint.setStyle(Paint.Style.FILL);
paint.setColor(hooked != null ? Color.YELLOW : Color.RED);
c.drawCircle(bobberX, bobberY, 14f, paint);
if (hooked != null) {
paint.setColor(Color.YELLOW);
paint.setTextSize(42f);
c.drawText("!", bobberX - 7f, bobberY - 22f, paint);
}
}
c.restore();
if (sickTimer > 0f) {
paint.setColor(Color.argb(60, 76, 175, 80));
c.drawRect(0, 0, w, h, paint);
}
paint.setColor(0xFF102027);
c.drawRect(0, 0, w, hudH, paint);
paint.setColor(Color.WHITE);
paint.setTextSize(28f);
String nextR = rawBag.isEmpty() ? "Empty" : rawBag.get(0).label;
String nextC = cookedBag.isEmpty() ? "Empty" : cookedBag.get(0).label;
c.drawText("Score: " + score + "   Raw Bag (" + rawBag.size() + "): " + nextR
+ "   Cooked (" + cookedBag.size() + "): " + nextC, 24f, 38f, paint);
c.drawText("Hunger:", 24f, 80f, paint);
paint.setColor(Color.DKGRAY);
c.drawRect(135f, 58f, 355f, 84f, paint);
paint.setColor(hunger > 30f ? 0xFF66BB6A : Color.RED);
c.drawRect(137f, 60f, 137f + 216f * (hunger / 100f), 82f, paint);
if (sickTimer > 0f) {
int mins = (int) (sickTimer / 60);
int secs = (int) (sickTimer % 60);
paint.setColor(0xFF76FF03);
c.drawText(String.format(Locale.US, "SICK (%s): %02d:%02d", sickReason, mins, secs),
380f, 80f, paint);
}
paint.setColor(0xFFFFF59D);
paint.setTextSize(25f);
c.drawText(status, 24f, 108f, paint);
float btnH = 68f;
float btnY = dockTop + (h - dockTop - btnH) / 2f;
cookBtn.set(w * 0.24f, btnY, w * 0.47f, btnY + btnH);
paint.setColor(!rawBag.isEmpty() && !cooking ? 0xFFEF6C00 : Color.GRAY);
c.drawRoundRect(cookBtn, 14f, 14f, paint);
paint.setColor(Color.WHITE);
paint.setTextSize(24f);
c.drawText("COOK (" + rawBag.size() + ")", cookBtn.left + 24f, cookBtn.centerY() + 8f, paint);
tossBtn.set(w * 0.50f, btnY, w * 0.70f, btnY + btnH);
paint.setColor(!rawBag.isEmpty() ? 0xFFC62828 : Color.GRAY);
c.drawRoundRect(tossBtn, 14f, 14f, paint);
paint.setColor(Color.WHITE);
c.drawText("TOSS RAW", tossBtn.left + 20f, tossBtn.centerY() + 8f, paint);
eatBtn.set(w * 0.73f, btnY, w * 0.96f, btnY + btnH);
paint.setColor(!cookedBag.isEmpty() ? 0xFF2E7D32 : Color.GRAY);
c.drawRoundRect(eatBtn, 14f, 14f, paint);
paint.setColor(Color.WHITE);
c.drawText("EAT (" + cookedBag.size() + ")", eatBtn.left + 28f, eatBtn.centerY() + 8f, paint);
holder.unlockCanvasAndPost(c);
}
@Override
public boolean onTouchEvent(MotionEvent ev) {
if (ev.getAction() != MotionEvent.ACTION_DOWN) return true;
float x = ev.getX();
float y = ev.getY();
float waterTop = getHeight() * 0.22f;
float dockTop = getHeight() * 0.82f;
if (cookBtn.contains(x, y)) {
if (!rawBag.isEmpty() && !cooking) {
cookItem = rawBag.remove(0);
cooking = true;
cookProg = 0f;
status = "Frying " + cookItem.label + " on the campfire...";
playTone(330, 100);
} else {
status = cooking ? "Skillet is busy!" : "Catch a fish first!";
}
return true;
}
if (tossBtn.contains(x, y)) {
if (!rawBag.isEmpty()) {
Species tossed = rawBag.remove(0);
status = "Tossed " + tossed.label + " back into the ocean.";
playTone(260, 90);
} else {
status = "Nothing in your raw bag to toss!";
}
return true;
}
if (eatBtn.contains(x, y)) {
if (!cookedBag.isEmpty()) {
Species meal = cookedBag.remove(0);
score += meal.points;
if (meal.safe) {
hunger = Math.min(100f, hunger + meal.hungerGain);
status = "Ate " + meal.label + "! +" + meal.points + " pts";
playTone(580, 140);
} else {
if (sickTimer > 0f && sickReason.equals(meal.label)) {
sickTimer *= 2f;
int mins = (int) (sickTimer / 60);
int secs = (int) (sickTimer % 60);
status = String.format(Locale.US, "DOUBLE POISON (%s)! Timer: %02d:%02d!", meal.label, mins, secs);
} else if (sickTimer > 0f) {
sickTimer += meal.sickSeconds;
sickReason = meal.label;
int mins = (int) (sickTimer / 60);
status = "EXTRA POISON! Timer stacked to " + mins + " min!";
} else {
sickTimer = meal.sickSeconds;
sickReason = meal.label;
int mins = (int) (meal.sickSeconds / 60);
status = "POISONED by " + meal.label + "! Sick for " + mins + " min!";
}
playTone(160, 350);
}
} else {
status = "Nothing cooked to eat!";
}
return true;
}
if (y >= waterTop && y <= dockTop) {
if (!lineCast) {
lineCast = true;
bobberX = x;
bobberY = y;
rippleRadius = 6f;
hooked = null;
status = "Bobber dropped! Wait for a bite...";
playTone(440, 80);
} else {
if (hooked != null) {
Species caught = hooked.type;
fishes.remove(hooked);
hooked = null;
r    awBag.add(caught);
status = "Caught " + caught.label + "! Tap COOK or TOSS RAW.";
playTone(740, 140);
} else {
status = "Reeled in empty!";
}
lineCast = false;
}
}
return true;
}
}
}
