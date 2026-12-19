package io.github.stevdrey.monada;

import javafx.animation.AnimationTimer;
import javafx.scene.canvas.*;
import javafx.scene.paint.*;
import javafx.scene.shape.*;

/** Original floating cat, drawn in a 120 by 110 coordinate system. */
final class Muna extends Canvas {
    private static final Color INK = Color.web("#302653");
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

    Muna() {
        super(108, 99);
        setAccessibleText("Muna · abrir o minimizar. Arrastrá para mover.");
        setStyle("-fx-cursor: hand;");
        draw(0);
        clock.start();
    }

    private void shape(String path, Paint color, double stroke) {
        g.beginPath();
        g.appendSVGPath(path);
        g.setFill(color);
        g.fill();
        if (stroke > 0) {
            g.setLineWidth(stroke);
            g.setStroke(INK);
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
                g.setStroke(INK);
                g.strokeLine(x-4,51,x+4,51);
            } else {
                oval(x-5,43,10,13,"#312343");
                oval(x-3,44,4,4,"white");
                oval(x,51,3,3,"#bcb3ff");
            }
        }
        shape("M51 56 Q54 62 58 56 Q61 62 65 56",Color.TRANSPARENT,2.2);
        shape("M54 51 Q58 49 62 51 Q58 58 54 51",INK,0);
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
        g.restore();
    }
}
