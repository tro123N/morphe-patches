package io.github.tro123n.blitzer;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * Small, self-contained 3D scenes. Local +Y follows traffic, the lens faces -Y, +Z is up.
 * Built once per kind. Only the navigation worker projects and rasterises them, on cache misses.
 * No GL context, Maps renderer state or I/O is needed.
 */
final class StreetModels {
    static final int SIZE = 224;
    static final float FOOT = .67f;
    private static final int W = SIZE * 2;
    private static final int INK = 0x152330, GLASS = 0x193751, BLUE = 0x1272cb, RED = 0xeb243b,
            WHITE = 0xf3f8ff, METAL = 0xb9c6cf, DARK = 0x344656, YELLOW = 0xffcf26, RUBBER = 0x171c23;
    private final Scene[] scenes = new Scene[Icons.CLOSURE];
    private final int[] pixels = new int[W * W];
    private final float[] depth = new float[W * W];
    private final int[] horizontal = new int[SIZE * SIZE];

    static int kind(int glyph, String code) {
        if (glyph == Icons.ROADWORKS || glyph == Icons.CLOSURE || "closure".equals(code)
                || "22".equals(code) || "26".equals(code)) return -1;
        return glyph >= 0 && glyph < Icons.CLOSURE ? glyph : Icons.HAZARD;
    }

    private static final class Point {
        final double x, y, z;
        float u, v, d;
        Point(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
    }

    private static final class Face {
        final Point a, b, c;
        final int color;

        Face(Point a, Point b, Point c, int rgb) {
            this.a = a; this.b = b; this.c = c;
            double x = b.x - a.x, y = b.y - a.y, z = b.z - a.z;
            double X = c.x - a.x, Y = c.y - a.y, Z = c.z - a.z;
            double nx = y*Z - z*Y, ny = z*X - x*Z, nz = x*Y - y*X;
            double len = Math.sqrt(nx*nx + ny*ny + nz*nz);
            double light = len < 1e-8 ? 0 : (-.49*nx - .42*ny + .76*nz) / len;
            double gain = .81 + .30 * light;
            if (rgb == METAL || rgb == GLASS || rgb == DARK || rgb == 0x536675) {
                double shine = len < 1e-8 ? 0 : Math.max(0, (-.41*nx-.91*ny+.08*nz) / len);
                gain += .36 * Math.pow(shine, 18);
            }
            color = 0xff000000 | shade(rgb >> 16, gain) << 16 | shade(rgb >> 8, gain) << 8 | shade(rgb, gain);
        }

        private static int shade(int c, double gain) { return Math.min(255, (int) ((c & 255) * gain)); }
    }

    private static final class Scene {
        final ArrayList<Point> points = new ArrayList<>();
        final ArrayList<Face> faces = new ArrayList<>();
        double dx, dy, cs = 1, sn;
        double scale = .335;

        void pose(double x, double y, double angle) {
            dx = x; dy = y; cs = Math.cos(angle); sn = Math.sin(angle);
        }

        Point p(double x, double y, double z) {
            Point r = new Point(dx + x*cs + y*sn, dy - x*sn + y*cs, z);
            points.add(r);
            return r;
        }

        void tri(Point a, Point b, Point c, int color) { faces.add(new Face(a, b, c, color)); }

        void quad(Point a, Point b, Point c, Point d, int color) {
            tri(a, b, c, color); tri(c, d, a, color);
        }

        void box(double x, double y, double z, double w, double l, double h, int color) {
            taper(x,y,z,w,l,w,l,h,color);
        }

        // Rectangular frustum with the lower face at z.
        void taper(double x, double y, double z, double w, double l, double topW, double topL, double h, int color) {
            Point a = p(x-w/2,y-l/2,z), b = p(x+w/2,y-l/2,z), c = p(x+w/2,y+l/2,z), d = p(x-w/2,y+l/2,z);
            Point e = p(x-topW/2,y-topL/2,z+h), f = p(x+topW/2,y-topL/2,z+h);
            Point g = p(x+topW/2,y+topL/2,z+h), i = p(x-topW/2,y+topL/2,z+h);
            quad(a,b,f,e,color); quad(b,c,g,f,color); quad(c,d,i,g,color);
            quad(d,a,e,i,color); quad(e,f,g,i,color); quad(d,c,b,a,color);
        }

        // Consecutive rounded rings form a solid with four radiused corners and bevels along its rims.
        void shell(double x, double y, double z, double w, double l, double h, double r, int color) {
            double bevel = Math.min(r*.5, h*.32);
            Point[] last = null;
            for (int level=0;level<4;level++) {
                double inset = level == 0 || level == 3 ? bevel : 0;
                double height = z + (level == 0 ? 0 : level == 1 ? bevel : level == 2 ? h-bevel : h);
                Point[] ring = new Point[24];
                for (int i=0;i<ring.length;i++) {
                    int corner = i / 6;
                    double angle = (corner + (i%6)/5.0)*Math.PI/2;
                    double cx = (corner == 0 || corner == 3 ? 1 : -1)*(w*.5-r);
                    double cy = (corner < 2 ? 1 : -1)*(l*.5-r);
                    ring[i] = p(x+cx+(r-inset)*Math.cos(angle), y+cy+(r-inset)*Math.sin(angle), height);
                }
                Point centre = p(x,y,height);
                for (int i=0;i<ring.length;i++) {
                    int j = (i+1)%ring.length;
                    if (last != null) quad(last[i],last[j],ring[j],ring[i],color);
                    if (level == 0) tri(centre,ring[j],ring[i],color);
                    if (level == 3) tri(centre,ring[i],ring[j],color);
                }
                last = ring;
            }
        }

        // A capped cylinder between any two points, with an orthonormal radial basis.
        void rod(double x, double y, double z, double u, double v, double w, double radius, int color) {
            double a = u-x, b = v-y, c = w-z, r = Math.hypot(a,b), len = Math.hypot(r,c);
            if (len < 1e-6) return;
            double i = r > 0 ? -b/r : 1, j = r > 0 ? a/r : 0;
            double k = -c*j/len, m = c*i/len, n = (a*j - b*i)/len;
            Point base = p(x,y,z), end = p(u,v,w), last = null, prev = null;
            int sides = radius >= .30 ? 48 : radius >= .1 ? 32 : radius >= .05 ? 16 : 10;
            for (int s = 0; s <= sides; s++) {
                double t = 2*Math.PI*s/sides, co = radius*Math.cos(t), si = radius*Math.sin(t);
                double ox = co*i + si*k, oy = co*j + si*m, oz = si*n;
                Point lo = p(x+ox,y+oy,z+oz), hi = p(u+ox,v+oy,w+oz);
                if (last != null) {
                    quad(last,lo,hi,prev,color);
                    tri(base,lo,last,color); tri(end,prev,hi,color);
                }
                last = lo; prev = hi;
            }
        }

        void post(double x, double y, double z, double h, double r, int color) {
            rod(x,y,z,x,y,z+h,r,color);
        }

        void lens(double x, double y, double z, double r, boolean flash) {
            rod(x,y,z,x,y-.055,z,r,METAL);
            rod(x,y-.05,z,x,y-.09,z,r*.84,INK);
            rod(x,y-.09,z,x,y-.104,z,r*.66,flash ? 0xff183c : 0x299ada);
            rod(x,y-.104,z,x,y-.115,z,r*.42,flash ? 0x9d051e : 0x07132d);
            rod(x,y-.115,z,x,y-.119,z,r*.26,flash ? 0xef2440 : 0x0c244e);
            rod(x-r*.22,y-.119,z+r*.23,x-r*.22,y-.123,z+r*.23,r*.15,WHITE);
            rod(x+r*.31,y-.119,z-r*.27,x+r*.31,y-.125,z-r*.27,r*.085,flash ? 0xffcb92 : 0x63d7ff);
        }

        void mobile() {
            // Tripod with telescopic legs, spreaders, locks and rubber feet.
            for (int i = 0; i < 3; i++) {
                double x = .77*Math.sin(2*Math.PI*i/3), y = .71*Math.cos(2*Math.PI*i/3);
                rod(x,y,.06,x*.13,y*.13,.97,.053,METAL);
                rod(x*.6,y*.6,.47,x*.13,y*.13,.97,.071,DARK);
                rod(0,0,.32,x*.65,y*.65,.42,.029,INK);
                rod(x*.7,y*.7,.36,x*.59,y*.59,.49,.079,YELLOW);
                post(x,y,0,.085,.097,RUBBER);
                post(x,y,.085,.037,.081,DARK);
                rod(x*.72,y*.72,.337,x*.68,y*.68,.383,.082,INK);
            }
            post(0,0,.28,.7,.058,INK);
            post(0,0,.86,.14,.26,INK);
            post(0,0,.98,.08,.23,YELLOW);
            taper(0,0,1.05,.79,.53,.9,.61,.09,0x697b79);
            shell(0,0,1.14,.90,.61,.61,.075,0x526862);
            shell(0,-.309,1.16,.81,.04,.55,.019,INK);
            for (int side : new int[]{-1,1}) {
                for (int i=0;i<2;i++) rod(.369*side,-.325,1.204+i*.456,.369*side,-.342,1.204+i*.456,.017,METAL);
            }
            lens(-.14,-.33,1.435,.235,false);
            lens(.232,-.33,1.49,.128,true);
            box(.23,-.352,1.265,.19,.04,.057,0x7ceda4);
            for (int s : new int[]{-1,1}) {
                box(.453*s,0,1.19,.018,.5,.067,YELLOW);
                for (int j=0;j<4;j++) box(.453*s,.15-j*.093,1.38,.025,.048,.22,INK);
            }
            box(0,.317,1.28,.6,.04,.34,INK);
            box(0,.34,1.34,.42,.02,.22,0x4699bd);
            shell(0,-.086,1.75,.97,.84,.065,.062,INK);
            shell(0,-.05,1.815,.928,.726,.061,.061,0x7f948a);
            box(0,-.494,1.765,.85,.027,.029,METAL);
            for (int s : new int[]{-1,1}) {
                post(.205*s,.053,1.873,.070,.042,DARK);
                box(s*.453,.216,1.58,.024,.038,.105,METAL);
                box(s*.453,-.211,1.58,.024,.038,.105,METAL);
            }
            rod(-.206,.053,1.94,.206,.053,1.94,.034,INK);
            rod(-.115,.053,1.94,.115,.053,1.94,.041,DARK);
        }

        void fixed() {
            post(0,0,0,.12,.43,DARK);
            post(0,0,.12,1.68,.339,0x536675);
            post(0,0,.132,.029,.347,METAL);
            post(0,0,.17,.026,.345,INK);
            for (int i=0;i<6;i++) {
                double angle = Math.PI*i/3;
                post(.384*Math.sin(angle),.384*Math.cos(angle),.115,.04,.024,METAL);
            }
            for (double z : new double[]{.62,1.27}) {
                post(0,0,z,.41,.35,GLASS);
                post(0,0,z+.347,.066,.352,INK);
                post(0,0,z+.018,.057,.352,INK);
                post(0,0,z-.045,.06,.36,METAL);
                post(0,0,z+.41,.06,.36,METAL);
                lens(0,-.32,z+.21,.174,z < 1);
            }
            post(0,0,1.79,.084,.365,METAL);
            post(0,0,1.874,.054,.308,DARK);
        }

        void wheel(double x, double y, double z, double r) {
            double side = Math.signum(x);
            rod(x-side*.15,y,z,x,y,z,r,RUBBER);
            rod(x,y,z,x+side*.025,y,z,.61*r,METAL);
            rod(x+side*.025,y,z,x+side*.032,y,z,.27*r,DARK);
        }

        void trailer() {
            scale = .37;
            box(0,0,.17,1.23,1.46,.21,DARK);
            taper(0,0,.32,1.43,1.59,1.12,1.35,.49,0xdee6e4);
            taper(0,0,.81,1.12,1.35,.92,1.07,.42,0x849692);
            box(0,-.665,.81,.96,.086,.37,INK);
            lens(-.21,-.71,1,.161,false); lens(.2,-.71,1,.147,true);
            shell(0,0,1.23,.99,1.16,.073,.068,0xe5eae9);
            shell(0,.034,1.302,.74,.85,.036,.034,0xb7c5c6);
            box(0,-.785,.354,.72,.041,.046,DARK);
            for (int i=0;i<4;i++) box(0,-.737-i*.007,.627-i*.045,.56,.052,.019,DARK);
            box(0,.72,.44,.74,.1,.18,INK);
            for (int s : new int[]{-1,1}) {
                wheel(.764*s,.11,.26,.26);
                box(s*.698,.1,.503,.21,.69,.07,WHITE);
                box(s*.412,.78,.425,.24,.055,.116,RED);
                box(s*.52,-.789,.36,.19,.042,.28,RED);
                rod(s*.52-.092,-.817,.4,s*.52+.092,-.817,.57,.047,WHITE);
                box(s*.572,0,.77,.075,.94,.085,YELLOW);
            }
        }

        void light() {
            post(0,0,0,.11,.31,INK); post(0,0,0,1.32,.094,METAL);
            box(0,0,.68,.67,.39,1.21,DARK);
            box(0,-.204,.72,.58,.04,1.13,INK);
            for (int i=0;i<3;i++) {
                double z = 1.63 - .35*i;
                rod(0,-.21,z,0,-.26,z,.148,i==0 ? 0xff1834 : i==1 ? 0xaa6c23 : 0x287a61);
                box(0,-.271,z+.146,.4,.21,.04,0x35434e);
            }
            box(.436,0,.96,.385,.44,.445,WHITE);
            lens(.436,-.22,1.18,.167,false);
        }

        void section() {
            for (int s : new int[]{-1,1}) {
                post(1.05*s,0,0,.17,.126,DARK);
                post(1.05*s,0,.17,1.24,.075,METAL);
                box(.56*s,-.075,1.19,.48,.52,.45,WHITE);
                lens(.56*s,-.338,1.415,.19,false);
            }
            box(0,0,1.64,2.31,.26,.15,DARK);
        }

        void car(int paint, boolean police, boolean open) {
            shell(0,0,.129,.73,1.46,.125,.09,DARK);
            shell(0,-.773,.182,.68,.069,.056,.031,INK);
            box(0,-.791,.254,.258,.021,.065,WHITE);
            box(0,.775,.256,.374,.022,.079,INK);
            box(0,.794,.28,.272,.017,.024,METAL);
            taper(0,0,.223,.8,1.56,.76,1.49,.22,paint);
            taper(0,.042,.443,.752,1.062,.61,.68,.261,GLASS);
            shell(0,.042,.704,.63,.69,.048,.067,paint);
            box(0,-.499,.427,.72,.065,.04,DARK);
            box(0,-.308,.675,.54,.04,.024,RED);
            quad(p(-.242,-.489,.458),p(-.138,-.489,.458),p(.008,-.32,.69),p(-.055,-.32,.69),0x526f88);
            for (int s : new int[]{-1,1}) {
                wheel(.423*s,.47,.168,.168); wheel(.423*s,-.47,.168,.168);
                rod(.38*s,0,.44,.302*s,0,.71,.023,paint);
                rod(.376*s,-.491,.445,.304*s,-.30,.71,.022,paint);
                rod(.376*s,.57,.445,.304*s,.385,.71,.022,paint);
                shell(.404*s,.358,.461,.117,.127,.067,.041,paint);
                box(.39*s,-.239,.396,.026,.113,.018,METAL);
                box(.247*s,-.775,.302,.19,.035,.086,RED);
                box(.247*s,.775,.302,.19,.035,.086,WHITE);
                if (police) {
                    box(.394*s,0,.27,.028,1.14,.136,BLUE);
                    box(.395*s,0,.393,.029,1.35,.055,YELLOW);
                    shell(.19*s,.07,.754,.21,.165,.118,.045,0x1285ff);
                    box(.19*s,-.015,.782,.139,.016,.037,0x93e2ff);
                    box(.296*s,-.769,.221,.111,.044,.035,YELLOW);
                    for (int i=0;i<4;i++) box(.409*s,-.401+i*.215,.288,.013,.082,.054,0xe3fb54);
                }
            }
            if (police) {
                box(0,.07,.75,.19,.155,.086,WHITE);
                box(0,-.766,.225,.42,.045,.147,BLUE);
                box(0,.644,.44,.65,.19,.019,BLUE);
            }
            if (open) {
                box(0,.644,.44,.59,.19,.02,INK);
                box(0,.591,.454,.671,.055,.35,paint);
            }
        }

        // Freestanding warning reflector with a raised, two-sided triangular face.
        void triangle(double z, double r, double y, int color) {
            Point a = p(-r,y,z), b = p(r,y,z), c = p(0,y,z+r*1.72);
            Point d = p(-r,-y,z), e = p(r,-y,z), f = p(0,-y,z+r*1.72);
            tri(a,b,c,color); tri(d,f,e,color);
            quad(b,e,f,c,color); quad(c,f,d,a,color); quad(a,d,e,b,color);
        }

        void warning(int kind) {
            box(0,0,0,1.21,.38,.106,DARK);
            post(0,0,.1,.414,.076,METAL);
            triangle(.35,.894,-.065,0xfc1c31);
            triangle(.47,.674,-.073,WHITE);
            for (int s : new int[]{-1,1}) {
                double y = .087*s;
                if (kind == Icons.ICE) {
                    for (int i=0;i<3;i++) {
                        double u = .296*Math.sin(i*Math.PI/3), v = .296*Math.cos(i*Math.PI/3);
                        rod(-u,y,.857-v,u,y,.857+v,.05,BLUE);
                    }
                } else if (kind == Icons.FOG) {
                    for (int i=0;i<3;i++) {
                        double len = .421-.091*i;
                        box(0,y,.628+.18*i,len*2,.056,.084,DARK);
                    }
                } else {
                    post(0,y,.791,.436,.091,INK);
                    post(0,y,.585,.13,.089,INK);
                }
            }
        }

        void build(int kind) {
            switch (kind) {
                case Icons.CAMERA_MOBILE: mobile(); break;
                case Icons.CAMERA_FIXED: fixed(); break;
                case Icons.TRAILER: trailer(); break;
                case Icons.RED_LIGHT: light(); break;
                case Icons.SECTION: section(); break;
                case Icons.POLICE: scale = .43; car(WHITE,true,false); break;
                case Icons.JAM:
                    scale = .276;
                    pose(-.45,.42,0); car(RED,false,false);
                    pose(.45,-.29,0); car(YELLOW,false,false);
                    break;
                case Icons.CRASH:
                    scale = .265;
                    pose(.4,.13,-.57); car(BLUE,false,false);
                    pose(-.43,.17,.62); car(RED,false,false);
                    pose(0,-.691,0); triangle(.075,.394,-.04,RED); triangle(.164,.236,-.05,WHITE);
                    break;
                case Icons.BREAKDOWN:
                    scale = .33;
                    pose(.185,.2,-.18); car(YELLOW,false,true);
                    pose(-.39,-.585,0); triangle(.04,.44,-.06,RED); triangle(.14,.267,-.07,WHITE);
                    break;
                default: warning(kind);
            }
        }
    }

    /** Perspective projection, z-buffer and a contact shadow. The ground origin never moves within a sprite. */
    int[] render(int kind, double yaw, double tilt) {
        Scene scene = scenes[kind];
        if (scene == null) {
            scene = new Scene();
            scene.build(kind);
            scenes[kind] = scene;
        }
        Arrays.fill(depth, -Float.MAX_VALUE);
        Arrays.fill(pixels, 0);
        double cs = Math.cos(Math.toRadians(yaw)), sn = Math.sin(Math.toRadians(yaw));
        double ct = Math.cos(Math.toRadians(tilt)), st = Math.sin(Math.toRadians(tilt));
        double scale = scene.scale * W;
        int n = scene.points.size();
        for (int i=0;i<n;i++) {
            Point p = scene.points.get(i);
            double x = p.x*cs + p.y*sn, y = p.y*cs - p.x*sn;
            double up = y*ct + p.z*st, t = 8/(8 - p.z*ct + y*st);
            p.u = (float) (x*t); p.v = (float) (-up*t); p.d = (float) t;
            scale = Math.min(scale, W*.465/Math.abs(p.u));
            scale = Math.min(scale, W*(p.v > 0 ? .297 : .637)/Math.abs(p.v));
        }
        for (int i=0;i<n;i++) {
            Point p = scene.points.get(i);
            p.u = (float) (W*.5 + p.u*scale); p.v = (float) (W*FOOT + p.v*scale);
        }
        for (int i=0;i<scene.faces.size();i++) raster(scene.faces.get(i));
        int[] out = new int[SIZE*SIZE];
        double w = scale * (kind == Icons.SECTION ? 1.16 : .85), h = scale*(.18+.59*ct);
        // Separable tent filter of subpixel coverage. A continuous halo replaces the eight hard samples
        // that left steps on diagonals. The colour and the silhouette are both resolved at 2x per axis.
        for (int y=0;y<SIZE;y++) {
            int row = y*SIZE;
            for (int x=0;x<SIZE;x++) {
                int pos = 2*(x+y*W);
                out[row+x] = (pixels[pos]>>>31)+(pixels[pos+1]>>>31)+(pixels[pos+W]>>>31)+(pixels[pos+W+1]>>>31);
            }
            for (int x=4;x<SIZE-4;x++) horizontal[row+x] = 5*out[row+x]
                    +4*(out[row+x-1]+out[row+x+1])+3*(out[row+x-2]+out[row+x+2])
                    +2*(out[row+x-3]+out[row+x+3])+out[row+x-4]+out[row+x+4];
        }
        for (int y=0;y<SIZE;y++) {
            double dy = (y*2-W*FOOT)/h;
            for (int x=0;x<SIZE;x++) {
                int pos = 2*(x+y*W);
                int a = pixels[pos], b = pixels[pos+1], c = pixels[pos+W], d = pixels[pos+W+1];
                int count = (a>>>31)+(b>>>31)+(c>>>31)+(d>>>31);
                int ink = 0;
                if (count < 4) {
                    double dx = (x*2-W*.52)/w;
                    double shade = 1 - dx*dx - dy*dy;
                    if (shade>0) ink = ((int)(112*shade*shade)<<24) | 0x122135;
                    if (y>=4 && y<SIZE-4) {
                        int i = y*SIZE+x;
                        int blur = 5*horizontal[i]+4*(horizontal[i-SIZE]+horizontal[i+SIZE])
                                +3*(horizontal[i-2*SIZE]+horizontal[i+2*SIZE])
                                +2*(horizontal[i-3*SIZE]+horizontal[i+3*SIZE])
                                +horizontal[i-4*SIZE]+horizontal[i+4*SIZE];
                        int halo = Math.min(209,(blur*147)>>9);
                        if (halo>0) {
                            int shadow = ((ink>>>24)*(255-halo))/255;
                            int alpha = halo + shadow;
                            int grey = (halo*255+shadow*36)/alpha;
                            ink = (alpha<<24) | (grey*0x010101);
                        }
                    }
                }
                if (count > 0) {
                    int mask = 0x00ff00ff;
                    int rb = (a&mask)+(b&mask)+(c&mask)+(d&mask);
                    int g = (a&0xff00)+(b&0xff00)+(c&0xff00)+(d&0xff00);
                    int bg = (4-count)*(ink>>>24);
                    int alpha = bg+count*255;
                    // Downsample in premultiplied space, return straight ARGB for Bitmap.createBitmap.
                    ink = ((alpha+2)/4 << 24) | (((rb>>16)*255+((ink>>16)&255)*bg)/alpha<<16)
                            | (((g>>8)*255+((ink>>8)&255)*bg)/alpha<<8)
                            | (((rb&65535)*255+(ink&255)*bg)/alpha);
                }
                out[y*SIZE+x] = ink;
            }
        }
        return out;
    }

    private void raster(Face f) {
        Point a = f.a, b = f.b, c = f.c;
        float bx = b.u-a.u, by = b.v-a.v, cx = c.u-a.u, cy = c.v-a.v;
        float det = bx*cy - by*cx;
        if (Math.abs(det)<.001f) return;
        int x0 = (int)Math.min(a.u,Math.min(b.u,c.u)), x1 = (int)Math.max(a.u,Math.max(b.u,c.u));
        int y0 = (int)Math.min(a.v,Math.min(b.v,c.v)), y1 = (int)Math.max(a.v,Math.max(b.v,c.v));
        for (int y=y0;y<=y1;y++) {
            float dy = y+.5f-a.v;
            float u = ((x0+.5f-a.u)*cy-dy*cx)/det, v = (dy*bx-(x0+.5f-a.u)*by)/det;
            float du = cy/det, dv = -by/det;
            for (int x=x0;x<=x1;x++,u+=du,v+=dv) {
                if (u<-.00001f || v<-.00001f || u+v>1.00001f) continue;
                float z = a.d + (b.d-a.d)*u + (c.d-a.d)*v;
                int index = y*W+x;
                if (z>depth[index]) {
                    depth[index] = z;
                    pixels[index] = f.color;
                }
            }
        }
    }
}
