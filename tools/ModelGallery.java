package io.github.tro123n.blitzer;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Draw the production renderer on a desktop JVM, with no Android or Maps dependencies.
 * javac -d build/gallery tools/ModelGallery.java extensions/blitzer/src/main/java/io/github/tro123n/blitzer/{Icons,StreetModels}.java
 * java -cp build/gallery io.github.tro123n.blitzer.ModelGallery docs/blitzer-3d.png
 */
public final class ModelGallery {
    private static final int[] TYPES = {Icons.CAMERA_MOBILE, Icons.TRAILER, Icons.CAMERA_FIXED, Icons.RED_LIGHT,
        Icons.SECTION, Icons.POLICE, Icons.JAM, Icons.CRASH, Icons.BREAKDOWN, Icons.ICE, Icons.FOG, Icons.HAZARD};
    private static final String[] LABELS = {"Mobiler Blitzer", "Messanhänger", "Fester Blitzer", "Ampelblitzer",
        "Abschnittskontrolle", "Polizei", "Stau", "Unfall", "Panne", "Glatteis", "Nebel", "Gefahr"};
    private final StreetModels models = new StreetModels();

    private BufferedImage sprite(int kind, int angle, int tilt) {
        int n = StreetModels.SIZE;
        BufferedImage image = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, n, n, models.render(kind, angle, tilt), 0, n);
        return image;
    }

    private BufferedImage gallery() {
        int w = 366, h = 232, m = 16;
        BufferedImage image = new BufferedImage(4*w+m, 3*h+m, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setFont(new Font("SansSerif", Font.BOLD, 22));
        for (int i=0; i<TYPES.length; i++) {
            int left = w*(i%4)+m, top = h*(i/4)+m;
            g.setColor(new Color(0x1C1C1E));
            g.fillRoundRect(left,top,w-m,h-m,50,50);
            for (int side=0; side<2; side++)
                g.drawImage(sprite(TYPES[i], side==0 ? 9 : 57, 57), left+side*164-1, top+5, 184, 184, null);
            g.setColor(Color.WHITE);
            int tw = g.getFontMetrics().stringWidth(LABELS[i]);
            g.drawString(LABELS[i],left+(w-m-tw)/2,top+191);
        }
        g.dispose();
        return image;
    }

    private BufferedImage poses(int size) {
        BufferedImage image = new BufferedImage(size*6, size*TYPES.length, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        for (int i=0; i<TYPES.length; i++) {
            for (int j=0; j<6; j++) {
                g.setColor(new Color(j<3 ? 0xf2f2f7 : 0x1c1c1e));
                g.fillRect(j*size,i*size,size,size);
                int angle = new int[]{0,75,180,270,24,139}[j];
                g.drawImage(sprite(TYPES[i],angle,j==4 ? 72 : j==3 ? 36 : 52),j*size,i*size,size,size,null);
            }
        }
        g.dispose();
        return image;
    }

    public static void main(String[] args) throws Exception {
        ModelGallery demo = new ModelGallery();
        ImageIO.write(demo.gallery(), "png", new File(args[0]));
        if (args.length > 1) ImageIO.write(demo.poses(StreetModels.SIZE), "png", new File(args[1]));
        if (args.length > 2) ImageIO.write(demo.poses(56), "png", new File(args[2]));
    }
}
