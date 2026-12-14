package com.example.fishinggame;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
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

    static class Fish {
        float x, y, speed, size;
        int color;
        boolean facingRight;

        Fish(float x, float y, float speed, float size, int color, boolean facingRight) {
            this.x = x;
            this.y = y;
            this.speed = speed;
            this.size = size;
            this.color = color;
            this.facingRight = facingRight;
        }
    }

    static class GameView extends SurfaceView implements Runnable {
        private Thread gameThread;
        private volatile boolean playing;
        private final SurfaceHolder holder;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random random = new Random();

        private final List<Fish> fishes = new ArrayList<>();
        private int rawFish = 0;
        private int cookedFish = 0;
        private int score = 0;
        private float hunger = 80f;

        private boolean lineCast = false;
        private float bobberX, bobberY;
        private Fish hookedFish = null;

        private boolean isCooking = false;
        private float cookProgress = 0f;

        private String statusText = "Tap the water to cast your line!";
        private long lastTime = System.currentTimeMillis();

        private final RectF cookBtn = new RectF();
        private final RectF eatBtn = new RectF();

        public GameView(Context context) {
            super(context);
            holder = getHolder();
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

                update(dt);
                draw();
            }
        }

        private void spawnFish(int w, int h) {
            float waterTop = h * 0.35f;
            float waterBottom = h * 0.78f;
            boolean right = random.nextBoolean();
            float size = 35f + random.nextFloat() * 25f;
            float y = waterTop + size + random.nextFloat() * (waterBottom - waterTop - size * 2);
            float x = right ? -size : w + size;
            float speed = (100f + random.nextFloat() * 140f) * (right ? 1 : -1);
            int[] colors = {
                Color.parseColor("#FF7043"),
                Color.parseColor("#FFCA28"),
                Color.parseColor("#26C6DA"),
                Color.parseColor("#AB47BC")
            };
            fishes.add(new Fish(x, y, speed, size, colors[random.nextInt(colors.length)], right));
        }

        private void update(float dt) {
            int w = getWidth();
            int h = getHeight();
            if (w == 0 || h == 0) return;

            while (fishes.size() < 6) {
                spawnFish(w, h);
            }

            hunger = Math.max(0f, hunger - dt * 1.5f);

            if (isCooking) {
                cookProgress += dt * 0.4f;
                if (cookProgress >= 1f) {
                    isCooking = false;
                    cookProgress = 0f;
                    cookedFish++;
                    statusText = "Fish cooked! Tap EAT to restore hunger.";
                }
            }

            Iterator<Fish> it = fishes.iterator();
            while (it.hasNext()) {
                Fish f = it.next();
                if (f == hookedFish) {
                    f.x = bobberX + (random.nextFloat() - 0.5f) * 14f;
                    f.y = bobberY + (random.nextFloat() - 0.5f) * 14f;
                    continue;
                }

                f.x += f.speed * dt;
                if ((f.facingRight && f.x > w + f.size * 2) || (!f.facingRight && f.x < -f.size * 2)) {
                    it.remove();
                    continue;
                }

                if (lineCast && hookedFish == null) {
                    float dx = f.x - bobberX;
                    float dy = f.y - bobberY;
                    if (Math.hypot(dx, dy) < f.size + 30f) {
                        hookedFish = f;
                        statusText = "BITE! Tap anywhere on water to reel in!";
                    }
                }
            }
        }

        private void draw() {
            if (!holder.getSurface().isValid()) return;
            Canvas c = holder.lockCanvas();
            if (c == null) return;

            int w = c.getWidth();
            int h = c.getHeight();
            float waterTop = h * 0.35f;
            float dockBottom = h * 0.80f;

            c.drawColor(Color.parseColor("#81D4FA"));

            paint.setColor(Color.parseColor("#FFEE58"));
            c.drawCircle(w - 120f, 110f, 60f, paint);

            paint.setColor(Color.parseColor("#0288D1"));
            c.drawRect(0, waterTop, w, dockBottom, paint);

            paint.setColor(Color.parseColor("#5D4037"));
            c.drawRect(0, dockBottom, w, h, paint);

            float fireX = w * 0.16f;
            float fireY = dockBottom + (h - dockBottom) * 0.55f;
            paint.setColor(Color.parseColor("#FF5722"));
            c.drawCircle(fireX, fireY, 34f, paint);
            paint.setColor(Color.parseColor("#FFC107"));
            c.drawCircle(fireX, fireY + 6f, 20f, paint);

            paint.setColor(Color.DKGRAY);
            c.drawCircle(fireX, fireY - 28f, 32f, paint);
            if (isCooking) {
                paint.setColor(Color.rgb(255, (int) (180 * (1 - cookProgress) + 120 * cookProgress), 60));
                c.drawOval(fireX - 22f, fireY - 40f, fireX + 22f, fireY - 16f, paint);
                paint.setColor(Color.BLACK);
                c.drawRect(fireX - 45f, fireY - 78f, fireX + 45f, fireY - 62f, paint);
                paint.setColor(Color.GREEN);
                c.drawRect(fireX - 43f, fireY - 76f, fireX - 43f + 86f * cookProgress, fireY - 64f, paint);
            }

            for (Fish f : fishes) {
                paint.setColor(f.color);
                c.drawOval(f.x - f.size, f.y - f.size * 0.55f, f.x + f.size, f.y + f.size * 0.55f, paint);
                float tailX = f.facingRight ? f.x - f.size : f.x + f.size;
                float dir = f.facingRight ? -1f : 1f;
                c.drawCircle(tailX + dir * 10f, f.y, f.size * 0.35f, paint);
                paint.setColor(Color.WHITE);
                float eyeX = f.facingRight ? f.x + f.size * 0.5f : f.x - f.size * 0.5f;
                c.drawCircle(eyeX, f.y - 6f, 6f, paint);
            }

            if (lineCast) {
                paint.setColor(Color.WHITE);
                paint.setStrokeWidth(4f);
                c.drawLine(w * 0.5f, dockBottom, bobberX, bobberY, paint);

                paint.setColor(hookedFish != null ? Color.YELLOW : Color.RED);
                c.drawCircle(bobberX, bobberY, 18f, paint);

                if (hookedFish != null) {
                    paint.setColor(Color.YELLOW);
                    paint.setTextSize(46f);
                    c.drawText("!", bobberX - 8f, bobberY - 28f, paint);
                }
            }

            paint.setColor(Color.argb(170, 0, 0, 0));
            c.drawRect(0, 0, w, 120f, paint);

            paint.setColor(Color.WHITE);
            paint.setTextSize(34f);
            c.drawText("Raw: " + rawFish + "   Cooked: " + cookedFish + "   Score: " + score, 30f, 50f, paint);

            c.drawText("Hunger:", 30f, 98f, paint);
            paint.setColor(Color.DKGRAY);
            c.drawRect(170f, 72f, 450f, 102f, paint);
            paint.setColor(hunger > 30f ? Color.parseColor("#66BB6A") : Color.RED);
            c.drawRect(172f, 74f, 172f + 276f * (hunger / 100f), 100f, paint);

            paint.setColor(Color.BLACK);
            paint.setTextSize(32f);
            c.drawText(statusText, 30f, waterTop - 20f, paint);

            float btnW = 240f;
            float btnH = 85f;
            float btnY = dockBottom + (h - dockBottom - btnH) / 2f;

            cookBtn.set(w * 0.36f, btnY, w * 0.36f + btnW, btnY + btnH);
            paint.setColor(rawFish > 0 && !isCooking ? Color.parseColor("#EF6C00") : Color.GRAY);
            c.drawRoundRect(cookBtn, 16f, 16f, paint);
            paint.setColor(Color.WHITE);
            paint.setTextSize(30f);
            String cookLabel = "COOK: " + rawFish;
            c.drawText(cookLabel, cookBtn.left + 42f, cookBtn.centerY() + 10f, paint);

            eatBtn.set(w * 0.66f, btnY, w * 0.66f + btnW, btnY + btnH);
            paint.setColor(cookedFish > 0 ? Color.parseColor("#2E7D32") : Color.GRAY);
            c.drawRoundRect(eatBtn, 16f, 16f, paint);
            paint.setColor(Color.WHITE);
            String eatLabel = "EAT: " + cookedFish;
c.drawText(eatLabel, eatBtn.left + 55f, eatBtn.centerY() + 10f, paint);
holder.unlockCanvasAndPost(c);
}
@Override
public boolean onTouchEvent(MotionEvent event) {
if (event.getAction() != MotionEvent.ACTION_DOWN) return true;
float x = event.getX();
float y = event.getY();
float waterTop = getHeight() * 0.35f;
float dockBottom = getHeight() * 0.80f;
if (cookBtn.contains(x, y)) {
if (rawFish > 0 && !isCooking) {
rawFish--;
isCooking = true;
cookProgress = 0f;
statusText = "Sizzling on the campfire...";
} else if (isCooking) {
statusText = "Already cooking a fish!";
} else {
statusText = "Catch a raw fish first!";
}
return true;
}
if (eatBtn.contains(x, y)) {
if (cookedFish > 0) {
cookedFish--;
hunger = Math.min(100f, hunger + 35f);
score += 100;
statusText = "Yum! +35 Hunger & +100 Score!";
} else {
statusText = "Cook a fish before eating!";
}
return true;
}
if (y >= waterTop && y <= dockBottom) {
if (!lineCast) {
lineCast = true;
bobberX = x;
bobberY = y;
hookedFish = null;
statusText = "Waiting for a fish to bite...";
} else {
if (hookedFish != null) {
fishes.remove(hookedFish);
hookedFish = null;
rawFish++;
score += 25;
statusText = "Caught a fish! Tap COOK to fry it.";
} else {
statusText = "Reeled in empty—wait for a bite!";
}
lineCast = false;
}
}
return true;
}
}
}
