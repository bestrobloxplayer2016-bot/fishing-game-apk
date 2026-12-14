package com.example.fishinggame;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.AudioManager;
import android.media.ToneGenerator;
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
        CLOWNFISH("Clownfish", true, 0, 100, 25f, 34f, Color.parseColor("#FF7043")),
        TUNA("Blue Tuna", true, 0, 200, 40f, 44f, Color.parseColor("#29B6F6")),
        GOLDEN_CARP("Golden Carp", true, 0, 450, 55f, 42f, Color.parseColor("#FFD54F")),
        JELLYFISH("Jellyfish", false, 60f, -50, 10f, 36f, Color.parseColor("#F48FB1")),
        OLD_BOOT("Old Boot", false, 60f, -50, 0f, 34f, Color.parseColor("#6D4C41")),
        PUFFERFISH("Pufferfish", false, 300f, -150, 5f, 40f, Color.parseColor("#DCE775"));

        final String label;
        final boolean safe;
        final float sickSeconds;
        final int points;
        final float hungerGain;
        final float size;
        final int color;

        Species(String label, boolean safe, float sickSeconds, int points, float hungerGain, float size, int color) {
            this.label = label;
            this.safe = safe;
            this.sickSeconds = sickSeconds;
            this.points = points;
            this.hungerGain = hungerGain;
            this.size = size;
            this.color = color;
        }
    }

    static class Fish {
        Species type;
        float x, y, speed;
        boolean facingRight;

        Fish(Species type, float x, float y, float speed, boolean facingRight) {
            this.type = type;
            this.x = x;
            this.y = y;
            this.speed = speed;
            this.facingRight = facingRight;
        }
    }

    static class GameView extends SurfaceView implements Runnable {
        private Thread gameThread;
        private volatile boolean playing;
        private final SurfaceHolder holder;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Random random = new Random();
        private ToneGenerator toneGen;

        private final List<Fish> fishes = new ArrayList<>();
        private final List<Species> rawBag = new ArrayList<>();
        private final List<Species> cookedBag = new ArrayList<>();

        private int score = 0;
        private float hunger = 85f;
        private float sickTimer = 0f;
        private String sickReason = "";

        private boolean lineCast = false;
        private float bobberX, bobberY;
        private Fish hookedFish = null;

        private boolean isCooking = false;
        private float cookProgress = 0f;
        private Species cookingSpecies = null;

        private String statusText = "Tap shallow or deep water to cast!";
        private long lastTime = System.currentTimeMillis();
        private float animTime = 0f;

        private final RectF cookBtn = new RectF();
        private final RectF eatBtn = new RectF();

        public GameView(Context context) {
            super(context);
            holder = getHolder();
            try {
                toneGen = new ToneGenerator(AudioManager.STREAM_MUSIC, 75);
            } catch (Exception ignored) {}
        }

        private void playBeep(int tone, int ms) {
            try {
                if (toneGen != null) toneGen.startTone(tone, ms);
            } catch (Exception ignored) {}
        }

        public void resume() {
            playing = true;
            lastTime = System.currentTimeMillis();
            gameThread = new Thread(this);
            gameThread.start();
        }

        public void pause() {
            playing = false;
            try {
                if (gameThread != null) gameThread.join();
            } catch (InterruptedException ignored) {}
        }

        @Override
        public void run() {
            while (playing) {
                long now = System.currentTimeMillis();
                float dt = Math.min((now - lastTime) / 1000f, 0.1f);
                lastTime = now;
                animTime += dt;

                update(dt);
                draw();
            }
        }

        private void spawnFish(int w, int h) {
            float waterTop = h * 0.18f;
            float waterBottom = h * 0.82f;
            float depthRange = waterBottom - waterTop;

            int roll = random.nextInt(100);
            Species sp;
            float minDepthRatio, maxDepthRatio, baseSpeed;

            if (roll < 28) {
                sp = Species.CLOWNFISH;
                minDepthRatio = 0.06f;
                maxDepthRatio = 0.35f;
                baseSpeed = 120f;
            } else if (roll < 52) {
                sp = Species.TUNA;
                minDepthRatio = 0.25f;
                maxDepthRatio = 0.65f;
                baseSpeed = 210f;
            } else if (roll < 68) {
                sp = Species.JELLYFISH;
                minDepthRatio = 0.20f;
                maxDepthRatio = 0.70f;
                baseSpeed = 65f;
            } else if (roll < 82) {
                sp = Species.PUFFERFISH;
                minDepthRatio = 0.55f;
                maxDepthRatio = 0.92f;
                baseSpeed = 95f;
            } else if (roll < 92) {
                sp = Species.GOLDEN_CARP;
                minDepthRatio = 0.65f;
                maxDepthRatio = 0.95f;
                baseSpeed = 165f;
            } else {
                sp = Species.OLD_BOOT;
                minDepthRatio = 0.82f;
                maxDepthRatio = 0.96f;
                baseSpeed = 45f;
            }

            boolean right = random.nextBoolean();
            float y = waterTop + depthRange * (minDepthRatio + random.nextFloat() * (maxDepthRatio - minDepthRatio));
            float x = right ? -sp.size * 2 : w + sp.size * 2;
            float speed = (baseSpeed + random.nextFloat() * 50f) * (right ? 1 : -1);
            fishes.add(new Fish(sp, x, y, speed, right));
        }

        private void update(float dt) {
            int w = getWidth();
            int h = getHeight();
            if (w == 0 || h == 0) return;

            while (fishes.size() < 11) {
                spawnFish(w, h);
            }

            if (sickTimer > 0f) {
                sickTimer = Math.max(0f, sickTimer - dt);
                hunger = Math.max(0f, hunger - dt * 3.2f);
                if (sickTimer == 0f) {
                    statusText = "You recovered from sickness!";
                }
            } else {
                hunger = Math.max(0f, hunger - dt * 1.1f);
            }

            if (isCooking && cookingSpecies != null) {
                cookProgress += dt * 0.45f;
                if (cookProgress >= 1f) {
                    isCooking = false;
                    cookProgress = 0f;
                    cookedBag.add(cookingSpecies);
                    statusText = "Cooked " + cookingSpecies.label + " ready! Tap EAT.";
                    playBeep(ToneGenerator.TONE_PROP_ACK, 180);
                    cookingSpecies = null;
                }
            }

            Iterator<Fish> it = fishes.iterator();
            while (it.hasNext()) {
                Fish f = it.next();
                if (f == hookedFish) {
                    f.x = bobberX + (random.nextFloat() - 0.5f) * 16f;
                    f.y = bobberY + (random.nextFloat() - 0.5f) * 16f;
                    continue;
                }

                f.x += f.speed * dt;
                if (f.type == Species.JELLYFISH) {
                    f.y += (float) Math.sin(animTime * 4f + f.x * 0.02f) * 35f * dt;
                }

                if ((f.facingRight && f.x > w + f.type.size * 3) || (!f.facingRight && f.x < -f.type.size * 3)) {
                    it.remove();
                    continue;
                }

                if (lineCast && hookedFish == null) {
                    float dx = f.x - bobberX;
                    float dy = f.y - bobberY;
                    if (Math.hypot(dx, dy) < f.type.size + 32f) {
                        hookedFish = f;
                        statusText = "BITE! Tap water to reel in!";
                        playBeep(ToneGenerator.TONE_PROP_BEEP2, 150);
                    }
                }
            }
        }

        private void drawSpecies(Canvas c, Fish f) {
            float s = f.type.size;
            float dir = f.facingRight ? 1f : -1f;
            paint.setColor(f.type.color);

            switch (f.type) {
                case CLOWNFISH:
                    c.drawOval(f.x - s, f.y - s * 0.55f, f.x + s, f.y + s * 0.55f, paint);
                    c.drawCircle(f.x - dir * s, f.y, s * 0.35f, paint);
                    paint.setColor(Color.WHITE);
                    c.drawRect(f.x - s * 0.15f, f.y - s * 0.5f, f.x + s * 0.15f, f.y + s * 0.5f, paint);
                    break;

                case TUNA:
                case GOLDEN_CARP:
                    c.drawOval(f.x - s * 1.15f, f.y - s * 0.5f, f.x + s * 1.15f, f.y + s * 0.5f, paint);
                    path.reset();
Use code with caution.
path.moveTo(f.x - dir * s * 1.1f, f.y);
path.lineTo(f.x - dir * s * 1.6f, f.y - s * 0.45f);
path.lineTo(f.x - dir * s * 1.6f, f.y + s * 0.45f);
path.close();
c.drawPath(path, paint);
break;
case PUFFERFISH:
c.drawCircle(f.x, f.y, s * 0.85f, paint);
paint.setStrokeWidth(4f);
for (int i = 0; i < 12; i++) {
double ang = i * Math.PI / 6.0;
float sx = f.x + (float) Math.cos(ang) * s * 1.08f;
float sy = f.y + (float) Math.sin(ang) * s * 1.08f;
c.drawLine(f.x, f.y, sx, sy, paint);
}
break;
case JELLYFISH:
c.drawArc(f.x - s * 0.8f, f.y - s * 0.8f, f.x + s * 0.8f, f.y + s * 0.4f, 180, 180, true, paint);
paint.setStrokeWidth(4f);
for (int t = -2; t <= 2; t++) {
float tx = f.x + t * s * 0.25f;
float wave = (float) Math.sin(animTime * 6f + t) * 8f;
c.drawLine(tx, f.y - s * 0.2f, tx + wave, f.y + s * 0.85f, paint);
}
return;
case OLD_BOOT:
c.drawRect(f.x - s * 0.4f, f.y - s * 0.7f, f.x + s * 0.2f, f.y + s * 0.4f, paint);
c.drawRect(f.x - s * 0.4f, f.y + s * 0.1f, f.x + s * 0.8f, f.y + s * 0.5f, paint);
return;
}
paint.setColor(Color.WHITE);
c.drawCircle(f.x + dir * s * 0.45f, f.y - s * 0.15f, 7f, paint);
paint.setColor(Color.BLACK);
c.drawCircle(f.x + dir * s * 0.5f, f.y - s * 0.15f, 3.5f, paint);
}
private void draw() {
if (!holder.getSurface().isValid()) return;
Canvas c = holder.lockCanvas();
if (c == null) return;
int w = c.getWidth();
int h = c.getHeight();
float waterTop = h * 0.18f;
float dockBottom = h * 0.83f;
c.save();
if (sickTimer > 0f) {
float wobble = (float) Math.sin(animTime * 7f) * 10f;
c.translate(wobble, (float) Math.cos(animTime * 5f) * 5f);
}
// Sky
c.drawColor(Color.parseColor("#81D4FA"));
// Deep Ocean Gradient
paint.setShader(new LinearGradient(
0, waterTop, 0, dockBottom,
Color.parseColor("#29B6F6"),
Color.parseColor("#011F4B"),
Shader.TileMode.CLAMP));
c.drawRect(0, waterTop, w, dockBottom, paint);
paint.setShader(null);
// Depth Zone Labels
paint.setColor(Color.argb(90, 255, 255, 255));
paint.setTextSize(24f);
c.drawText("SHALLOW (Clownfish)", 24f, waterTop + 36f, paint);
c.drawText("MID-DEPTH (Tuna / Jellyfish)", 24f, waterTop + (dockBottom - waterTop) * 0.5f, paint);
c.drawText("DEEP ABYSS (Golden Carp / Pufferfish / Boots)", 24f, dockBottom - 18f, paint);
// Wooden Dock & Campfire Ground
paint.setColor(Color.parseColor("#4E342E"));
c.drawRect(0, dockBottom, w, h, paint);
// Campfire & Skillet
float fireX = w * 0.14f;
float fireY = dockBottom + (h - dockBottom) * 0.58f;
paint.setColor(Color.parseColor("#FF5722"));
c.drawCircle(fireX, fireY, 32f, paint);
paint.setColor(Color.parseColor("#FFC107"));
c.drawCircle(fireX, fireY + 5f, 18f, paint);
paint.setColor(Color.DKGRAY);
c.drawCircle(fireX, fireY - 26f, 30f, paint);
if (isCooking && cookingSpecies != null) {
paint.setColor(cookingSpecies.color);
c.drawOval(fireX - 20f, fireY - 38f, fireX + 20f, fireY - 14f, paint);
paint.setColor(Color.BLACK);
c.drawRect(fireX - 45f, fireY - 74f, fireX + 45f, fireY - 58f, paint);
paint.setColor(Color.GREEN);
c.drawRect(fireX - 43f, fireY - 72f, fireX - 43f + 86f * cookProgress, fireY - 60f, paint);
}
// Swim Fish
for (Fish f : fishes) {
drawSpecies(c, f);
}
// Fishing Line & Bobber
if (lineCast) {
paint.setColor(Color.WHITE);
paint.setStrokeWidth(3.5f);
c.drawLine(w * 0.5f, dockBottom, bobberX, bobberY, paint);
paint.setColor(hookedFish != null ? Color.YELLOW : Color.RED);
c.drawCircle(bobberX, bobberY, 16f, paint);
if (hookedFish != null) {
paint.setColor(Color.YELLOW);
paint.setTextSize(44f);
c.drawText("!", bobberX - 8f, bobberY - 24f, paint);
}
}
c.restore();
// Sickness Poison Tint Overlay
if (sickTimer > 0f) {
paint.setColor(Color.argb(65, 76, 175, 80));
c.drawRect(0, 0, w, h, paint);
}
// HUD Top Bar
paint.setColor(Color.argb(185, 0, 0, 0));
c.drawRect(0, 0, w, waterTop, paint);
paint.setColor(Color.WHITE);
paint.setTextSize(30f);
String nextRaw = rawBag.isEmpty() ? "None" : rawBag.get(0).label;
String nextCooked = cookedBag.isEmpty() ? "None" : cookedBag.get(0).label;
c.drawText("Score: " + score + "   Next Raw: " + nextRaw + " (" + rawBag.size() + ")   Next Cooked: " + nextCooked + " (" + cookedBag.size() + ")", 24f, 42f, paint);
// Hunger Bar
c.drawText("Hunger:", 24f, 86f, paint);
paint.setColor(Color.DKGRAY);
c.drawRect(145f, 62f, 380f, 90f, paint);
paint.setColor(hunger > 30f ? Color.parseColor("#66BB6A") : Color.RED);
c.drawRect(147f, 64f, 147f + 231f * (hunger / 100f), 88f, paint);
// Sickness Countdown Timer
if (sickTimer > 0f) {
int mins = (int) (sickTimer / 60);
int secs = (int) (sickTimer % 60);
paint.setColor(Color.parseColor("#76FF03"));
String timerStr = String.format(Locale.US, "SICK (%s): %02d:%02d", sickReason, mins, secs);
c.drawText(timerStr, 410f, 86f, paint);
}
// Status Banner
paint.setColor(Color.parseColor("#FFF59D"));
paint.setTextSize(28f);
c.drawText(statusText, 24f, waterTop - 14f, paint);
// Bottom Dock Buttons
float btnW = 280f;
float btnH = 74f;
float btnY = dockBottom + (h - dockBottom - btnH) / 2f;
cookBtn.set(w * 0.30f, btnY, w * 0.30f + btnW, btnY + btnH);
paint.setColor(!rawBag.isEmpty() && !isCooking ? Color.parseColor("#EF6C00") : Color.GRAY);
c.drawRoundRect(cookBtn, 16f, 16f, paint);
paint.setColor(Color.WHITE);
paint.setTextSize(26f);
String cookLabel = rawBag.isEmpty() ? "COOK (0)" : "COOK: " + rawBag.get(0).label;
c.drawText(cookLabel, cookBtn.left + 20f, cookBtn.centerY() + 9f, paint);
eatBtn.set(w * 0.64f, btnY, w * 0.64f + btnW, btnY + btnH);
paint.setColor(!cookedBag.isEmpty() ? Color.parseColor("#2E7D32") : Color.GRAY);
c.drawRoundRect(eatBtn, 16f, 16f, paint);
paint.setColor(Color.WHITE);
String eatLabel = cookedBag.isEmpty() ? "EAT (0)" : "EAT: " + cookedBag.get(0).label;
c.drawText(eatLabel, eatBtn.left + 20f, eatBtn.centerY() + 9f, paint);
holder.unlockCanvasAndPost(c);
}
@Override
public boolean onTouchEvent(MotionEvent event) {
if (event.getAction() != MotionEvent.ACTION_DOWN) return true;
float x = event.getX();
float y = event.getY();
float waterTop = getHeight() * 0.18f;
float dockBottom = getHeight() * 0.83f;
if (cookBtn.contains(x, y)) {
if (!rawBag.isEmpty() && !isCooking) {
cookingSpecies = rawBag.remove(0);
isCooking = true;
cookProgress = 0f;
statusText = "Cooking " + cookingSpecies.label + "...";
} else if (isCooking) {
statusText = "Skillet is busy!";
} else {
statusText = "Catch something first!";
}
return true;
}
if (eatBtn.contains(x, y)) {
if (!cookedBag.isEmpty()) {
Species meal = cookedBag.remove(0);
score += meal.points;
if (meal.safe) {
hunger = Math.min(100f, hunger + meal.hungerGain);
statusText = "Ate " + meal.label + "! +" + meal.points + " pts";
playBeep(ToneGenerator.TONE_PROP_BEEP, 120);
} else {
sickTimer = Math.max(sickTimer, meal.sickSeconds);
sickReason = meal.label;
int mins = (int) (meal.sickSeconds / 60);
statusText = "POISONED by " + meal.label + "! Sick for " + mins + " min!";
playBeep(ToneGenerator.TONE_CDMA_ABBR_ALERT, 400);
}
} else {
statusText = "Nothing cooked to eat!";
}
return true;
}
if (y >= waterTop && y <= dockBottom) {
if (!lineCast) {
lineCast = true;
bobberX = x;
bobberY = y;
hookedFish = null;
statusText = "Line cast! Waiting for a bite...";
playBeep(ToneGenerator.TONE_PROP_PROMPT, 80);
} else {
if (hookedFish != null) {
Species caught = hookedFish.type;
fishes.remove(hookedFish);
hookedFish = null;
rawBag.add(caught);
statusText = "Caught a " + caught.label + "! Tap COOK.";
playBeep(ToneGenerator.TONE_PROP_ACK, 150);
} else {
statusText = "Reeled in empty!";
}
lineCast = false;
}
}
return true;
}
}
}
