package io.github.stevdrey.monada;

import javafx.animation.AnimationTimer;
import javafx.scene.canvas.*;
import javafx.scene.paint.*;
import javafx.scene.shape.*;

/** One animation clock and hit target for both 120 × 110 drawings. */
final class PetCanvas extends Canvas {
    private static final Color PLUM = Color.web("#302653");
    private static final Color NAVY = Color.web("#0e1c30");
    private Mascot mascot;
    private Color ink;
    private final GraphicsContext g = getGraphicsContext2D();
    private final AnimationTimer clock = new AnimationTimer() {
        private long last;
        @Override public void handle(long now) {
            if (now - last > 50_000_000) {
                draw(now / 1e9);
                last = now;
            }
        }
    };
    boolean listening;
    boolean waiting;

    PetCanvas() {
        super(108, 99);
        sceneProperty().addListener((observable, oldScene, scene) -> {
            if (scene == null) clock.stop();
            else clock.start();
        });
        setStyle("-fx-cursor: hand;");
    }

    void select(Mascot choice) {
        mascot = choice;
        ink = choice == Mascot.MUNA ? PLUM : NAVY;
        setAccessibleText(choice.displayName + " · abrir o minimizar. Arrastrá para mover.");
        draw(0);
    }

    private void shape(String path, Paint color, double stroke) {
        g.beginPath();
        g.appendSVGPath(path);
        g.setFill(color);
        g.fill();
        if (stroke > 0) {
            g.setLineWidth(stroke);
            g.setStroke(ink);
            g.stroke();
        }
    }

    private void oval(double x, double y, double w, double h, String color) {
        g.setFill(Color.web(color));
        g.fillOval(x, y, w, h);
    }

    private void star(double x, double y, double radius) {
        g.save();
        g.translate(x, y);
        g.scale(radius, radius);
        shape("M0 -1 Q.18 -.16 1 0 Q.18 .16 0 1 Q-.18 .16 -1 0 Q-.18 -.16 0 -1Z",
                Color.web("#ffdc79"), .12);
        g.restore();
    }

    void draw(double time) {
        g.clearRect(0, 0, getWidth(), getHeight());
        g.save();
        g.scale(.9,.9);
        g.setLineJoin(StrokeLineJoin.ROUND);
        g.setLineCap(StrokeLineCap.ROUND);
        double bounce = Math.sin(time * 2.5);
        oval(30 + bounce * 3,98,58 - bounce * 6,7,"#34225b38");
        g.translate(0, 2.5 * bounce);
        if (mascot == Mascot.MUNA) drawMuna(time, bounce);
        else drawRoko(time, bounce);
        g.restore();
    }

    private void drawMuna(double time, double bounce) {
        var fur = new LinearGradient(.32,0,.58,1,true,CycleMethod.NO_CYCLE,
                new Stop(0,Color.web("#f2e7ff")), new Stop(.52,Color.web("#c8b2ff")),
                new Stop(1,Color.web("#9675e9")));
        shape("M78 72 C100 76 95 55 105 55 C120 55 112 92 79 86Z",fur,3);
        shape("M32 52 Q15 96 55 94 Q99 97 85 53Z",fur,3);
        oval(40,67,36,24,"#fff7ef");
        shape("M25 37 Q21 7 29 10 Q37 11 47 22 Q58 19 69 22 Q86 5 90 11 Q94 17 91 37 "
                + "C113 75 74 75 58 75 C29 75 1 67 25 37Z",fur,3.2);
        shape("M30 31 Q27 12 33 19 L41 25Z M76 25 Q89 10 85 30Z",Color.web("#f893ac"),0);
        shape("M25 56 C26 32 44 35 57 39 C73 33 91 34 91 55 C91 77 26 78 25 56",Color.web("#fff9f0"),0);
        oval(30,54,10,6,"#ffadbd");
        oval(75,54,10,6,"#ffadbd");
        for (int x : new int[]{42,73}) {
            if (time % 4.4 > 4.23) {
                g.setLineWidth(3);
                g.setStroke(ink);
                g.strokeLine(x-4,51,x+4,51);
            } else {
                oval(x-5,43,10,13,"#312343");
                oval(x-3,44,4,4,"white");
                oval(x,51,3,3,"#bcb3ff");
            }
        }
        shape("M51 56 Q54 62 58 56 Q61 62 65 56",Color.TRANSPARENT,2.2);
        shape("M54 51 Q58 49 62 51 Q58 58 54 51",ink,0);
        shape("M34 74 C28 86 44 91 47 77 M69 77 C72 91 88 86 82 74",fur,2.6);
        star(84,34,8);
        if (listening) {
            for (int i=0; i<5; i++) {
                double high = 8 + Math.sin(time*9+i*1.6)*5;
                oval(45+i*6,82-high/2,4,high,"#5839bc");
            }
        } else star(58,82,7);
        star(12,33,5+bounce*1.4);
        star(104,18,waiting ? 10+bounce*2 : 6-bounce);
        if (waiting) oval(105,30,5,5,"#f3b83d");
    }

    private void drawRoko(double time, double bounce) {
        var coat = new LinearGradient(.25,0,.6,1,true,CycleMethod.NO_CYCLE,
                new Stop(0,Color.web("#587b99")), new Stop(.56,Color.web("#304f70")),
                new Stop(1,Color.web("#1c344f")));
        var snow = Color.web("#f1f7fb");
        var silver = Color.web("#a7c3d6");
        var scarf = Color.web("#ff8539");

        // The tail pivots behind the body, with a separate white tip.
        g.save();
        g.translate(81,86);
        g.rotate(8 * Math.sin(3*time));
        g.translate(-81,-86);
        shape("M75 77 Q95 81 99 58 L104 63 L111 50 Q123 93 78 90 Z",coat,3);
        shape("M97 68 L100 61 L104 66 L111 55 Q114 66 110 75 L108 71 L102 76Z",snow,0);
        g.restore();

        shape("M33 63 Q20 98 47 93 L72 93 Q96 95 83 63Z",coat,3);
        shape("M40 70 L45 85 L58 93 L71 85 L76 70Z",silver,0);
        shape("M31 86 Q37 78 46 84 Q52 93 44 94 H33 Q26 94 31 86Z "
                + "M70 86 Q78 78 85 85 Q92 94 82 94 H72 Q66 94 70 86Z",snow,2.6);
        shape("M31 64 L12 76 L22 77 L18 86 Q32 83 42 71Z",scarf,2.7);
        shape("M28 62 Q58 71 87 62 L83 75 L59 88 L32 75Z",scarf,2.8);
        shape("M34 71 L58 78 L80 70 L59 85Z",Color.web("#c84b26"),0);

        // Pointed ears, angular cheek tufts and a pale husky mask.
        shape("M23 40 Q15 19 21 7 Q29 7 44 22 L53 19 L49 15 L64 18 L72 21 "
                + "Q87 7 95 7 Q101 19 93 40 L102 51 L95 51 L100 60 L88 60 "
                + "Q72 74 58 74 Q41 74 27 60 L16 60 L21 51 L14 51Z",coat,3.2);
        shape("M26 34 Q22 21 24 14 L38 26Z M78 26 L92 14 Q94 21 90 34Z",NAVY,0);
        shape("M27 28 L26 19 L34 26Z M82 26 L90 19 L89 28Z",Color.web("#f4af7b"),0);
        shape("M20 57 L32 43 Q42 36 53 49 L58 42 L63 49 Q75 35 84 43 L96 57 L87 56 "
                + "Q58 86 29 56Z",silver,0);
        shape("M25 56 Q33 33 53 48 L58 40 L63 48 Q83 33 91 56 L83 55 Q58 84 33 55Z",snow,0);
        shape("M30 34 Q32 26 40 30 L50 38 Q39 35 30 34Z M66 38 L76 30 Q84 26 86 34Z",snow,0);
        for (int x : new int[]{41,75}) {
            if (time % 5.1 > 4.94) {
                g.setStroke(NAVY);
                g.setLineWidth(3);
                g.strokeLine(x-5,48,x+5,48);
            } else {
                oval(x-6,41,12,14,"#101e33");
                oval(x-4,44,8,10,"#29d2ec");
                oval(x-3,42,6,9,"#101e33");
                oval(x-3,43,3.5,3.5,"white");
            }
        }
        shape("M51 54 Q58 51 65 54 Q64 60 58 61 Q52 60 51 54Z",NAVY,0);
        shape("M51 62 Q58 68 66 61",Color.TRANSPARENT,2.1);

        if (listening) {
            shape("M42 74 H74 Q78 80 74 86 H42 Q38 80 42 74Z",NAVY,1.5);
            for (int i=0; i<5; i++) {
                double high = 7 + Math.sin(time*10+i*1.5)*4;
                oval(44+i*6,80-high/2,4,high,"#5ff3e2");
            }
        } else {
            shape("M58 72 L66 80 L58 88 L50 80Z",NAVY,1.5);
            shape("M58 75 L62 80 L58 85 L54 80Z",Color.web("#55efd9"),0);
        }
        if (waiting) {
            g.translate(104,21+bounce*2);
            shape("M0 -11 Q12 -11 11 0 Q11 11 0 11 Q-11 11 -11 0 Q-11 -11 0 -11",scarf,2.5);
            oval(-1.8,-7,3.6,9,"#0e1c30");
            oval(-1.8,4,3.6,3.6,"#0e1c30");
        }
    }
}
