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
    // A shadow plane at sprite resolution. Reused for all camera angles.
    private final byte[] mask = new byte[SIZE * SIZE];
    private final short[] soft = new short[SIZE * SIZE];
    private final int[] horizontal = new int[SIZE * SIZE];

    static int kind(int glyph, String code) {
        if (glyph == Icons.ROADWORKS || glyph == Icons.CLOSURE || "closure".equals(code)
                || "22".equals(code) || "26".equals(code)) return -1;
        return glyph >= 0 && glyph < Icons.CLOSURE ? glyph : Icons.HAZARD;
    }

    private static final class Point {
        final double x, y, z;
        float u, v, d, sx, sy;
        Point(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
    }

    private static final class Face {
        final Point a, b, c;
        final int rgb;
        final float nx, ny, nz;
        final int reflect;

        Face(Point a, Point b, Point c, int rgb) {
            this.a = a; this.b = b; this.c = c;
            this.rgb = rgb;
            double x = b.x - a.x, y = b.y - a.y, z = b.z - a.z;
            double X = c.x - a.x, Y = c.y - a.y, Z = c.z - a.z;
            double i = y*Z - z*Y, j = z*X - x*Z, k = x*Y - y*X;
            double len = Math.sqrt(i*i + j*j + k*k);
            double inv = len < 1e-8 ? 0 : 1 / len;
            nx = (float) (i*inv); ny = (float) (j*inv); nz = (float) (k*inv);
            reflect = rgb == GLASS ? 86 : rgb == METAL || rgb == 0x536675 ? 65
                    : rgb == DARK || rgb == INK ? 31 : rgb == RUBBER ? 4 : 15;
        }

        /** Fixed key light in the viewer's frame. Gloss follows the half-vector between
         * that light and the eye, instead of being painted onto one side of the object. */
        int lit(Light light) {
            float diffuse = nx*light.x + ny*light.y + nz*.80f;
            float gain = .78f + .35f*diffuse + .07f*nz;
            float spec = Math.max(0, nx*light.hx + ny*light.hy + nz*light.hz);
            spec *= spec; spec *= spec; spec *= spec; spec *= spec;
            int shine = (int) (reflect * spec * spec);
            return 0xff000000 | shade(rgb >> 16, gain, shine) << 16 | shade(rgb >> 8, gain, shine) << 8
                    | shade(rgb, gain, shine);
        }

        private static int shade(int c, float gain, int shine) {
            return Math.min(255, (int) ((c & 255) * gain) + shine);
        }
    }

    private static final class Light {
        final float x, y, hx, hy, hz;
        Light(double cs, double sn, double ct, double st) {
            x = (float) (-.48*cs + .36*sn);
            y = (float) (-.48*sn - .36*cs);
            double u = x + sn*st, v = y - cs*st, w = .80 + ct;
            double inv = 1 / Math.sqrt(u*u + v*v + w*w);
            hx = (float) (u*inv); hy = (float) (v*inv); hz = (float) (w*inv);
        }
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

        /** A recessed glass element with a metal rim. Only the exposed edges are rings.
         * The optical coating and reflection are continuous at a 40–60 dp display size. */
        void lens(double x, double y, double z, double r, boolean flash) {
            rod(x,y,z,x,y-.043,z,r,0x697684);
            rod(x,y-.04,z,x,y-.058,z,r*.95,METAL);
            rod(x,y-.058,z,x,y-.085,z,r*.87,0x0B1119);
            rod(x,y-.085,z,x,y-.097,z,r*.71,flash ? 0xD51A25 : 0x367B96);
            rod(x,y-.097,z,x,y-.102,z,r*.62,flash ? 0x940B18 : 0x112540);
            if (flash) {
                // Dark red filter with a honeycomb of individual emitters behind it.
                for (int i=0; i<6; i++) {
                    double a = i*Math.PI/3, u = x+r*.403*Math.sin(a), v = z+r*.403*Math.cos(a);
                    rod(u,y-.102,v,u,y-.108,v,r*.162,0xF32C32);
                }
                rod(x,y-.102,z,x,y-.109,z,r*.17,0xFF805E);
                rod(x-r*.21,y-.109,z+r*.345,x-r*.21,y-.111,z+r*.345,r*.081,0xFFC5A8);
            } else {
                // Multi-coated inner glass, a deep pupil and two reflected highlights.
                rod(x,y-.102,z,x,y-.105,z,r*.48,0x185282);
                rod(x,y-.105,z,x,y-.108,z,r*.37,0x060B1A);
                rod(x,y-.108,z,x,y-.109,z,r*.22,0x091527);
                rod(x-r*.25,y-.109,z+r*.28,x-r*.25,y-.113,z+r*.28,r*.142,WHITE);
                rod(x+r*.26,y-.109,z-r*.26,x+r*.26,y-.112,z-r*.26,r*.075,0x71DAEF);
                for (int i=0; i<9; i++) {
                    double a = .45+i*.213, b = a+.214;
                    double inner = .5+.07*Math.abs(i-4)/4;
                    quad(p(x+r*.60*Math.cos(a),y-.107,z+r*.60*Math.sin(a)),
                            p(x+r*inner*Math.cos(a),y-.107,z+r*inner*Math.sin(a)),
                            p(x+r*inner*Math.cos(b),y-.107,z+r*inner*Math.sin(b)),
                            p(x+r*.60*Math.cos(b),y-.107,z+r*.60*Math.sin(b)),0x91CBE5);
                }
            }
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
            box(0,.34,1.34,.42,.02,.22,0x215B72);
            box(0,.353,1.463,.325,.01,.025,0x87CBCC);
            box(.084,.353,1.401,.156,.01,.02,0x528D9C);
            box(-.13,.353,1.36,.091,.01,.054,0x63D082);
            for (int j=-1; j<=1; j++) rod(j*.082,.34,1.302,j*.082,.35,1.302,.023,METAL);
            // Locking knobs and strain relief on the swivel head.
            rod(.154,0,.94,.376,0,.94,.033,METAL);
            rod(.334,0,.94,.413,0,.94,.075,DARK);
            rod(-.155,0,.94,-.294,.211,.76,.032,INK);
            rod(-.294,.211,.76,-.38,.435,.62,.047,RUBBER);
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
            // Hinged service panel on the rear, with powder-coated seams and cylinder lock.
            box(0,.334,.222,.237,.026,.319,INK);
            box(0,.349,.233,.216,.013,.297,0x536675);
            rod(-.062,.353,.406,-.062,.373,.406,.029,METAL);
            for (int i=0; i<3; i++) box(0,.357,.26+i*.026,.157,.01,.011,DARK);
            for (int s : new int[]{-1,1}) {
                post(.332*s,.056,.235,.35,.013,DARK);
                post(.337*s,0,1.107,.11,.015,DARK);
            }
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
                // Reinforced window edges give the column a readable front and back.
                for (int s : new int[]{-1,1}) {
                    post(.334*s,.092,z+.073,.28,.016,INK);
                    post(.283*s,-.203,z+.074,.271,.012,0x546A79);
                }
                lens(0,-.318,z+.21,.174,z < 1);
            }
            post(0,0,1.79,.084,.365,METAL);
            post(0,0,1.874,.044,.329,DARK);
            post(0,0,1.918,.016,.298,0x536675);
            post(0,0,1.934,.006,.258,DARK);
            for (int i=0; i<4; i++) {
                double angle = .785+Math.PI*i/2;
                post(.274*Math.sin(angle),.274*Math.cos(angle),1.932,.008,.013,WHITE);
            }
        }

        void wheel(double x, double y, double z, double r) {
            double side = Math.signum(x);
            rod(x-side*.15,y,z,x,y,z,r,RUBBER);
            rod(x,y,z,x+side*.025,y,z,.61*r,METAL);
            rod(x+side*.025,y,z,x+side*.032,y,z,.27*r,DARK);
            if (r > .20) {
                for (int i=0; i<5; i++) {
                    double a = 2*Math.PI*i/5, u = y+.44*r*Math.sin(a), v = z+.44*r*Math.cos(a);
                    rod(x+side*.025,u,v,x+side*.03,u,v,.021,INK);
                }
            }
        }

        void trailer() {
            scale = .37;
            box(0,0,.17,1.23,1.46,.21,DARK);
            taper(0,0,.32,1.43,1.59,1.12,1.35,.49,0xdee6e4);
            taper(0,0,.81,1.12,1.35,.92,1.07,.42,0x849692);
            box(0,-.665,.81,.96,.086,.37,INK);
            lens(-.21,-.71,1,.161,false); lens(.2,-.71,1,.147,true);
            shell(0,0,1.23,.99,1.16,.073,.068,0xe5eae9);
            // The solar panel, rain visor and recessed vents are visible at high map pitch.
            shell(0,.034,1.302,.82,.955,.029,.028,METAL);
            box(0,.034,1.331,.77,.89,.009,0x203446);
            for (int row=0; row<5; row++)
                for (int col=0; col<4; col++)
                    box((col-1.5)*.182,.034+(row-2)*.171,1.34,.168,.155,.007,
                            row+col<3 ? 0x3D5978 : 0x2A405B);
            shell(0,-.633,1.184,1.02,.198,.05,.024,0xEBEEEB);
            box(0,-.713,1.172,.934,.03,.021,INK);
            box(0,.648,.835,.676,.113,.291,0x586673);
            for (int i=0; i<4; i++) box(0,.71,.863+i*.06,.623,.035,.021,DARK);
            box(0,.776,.396,.44,.037,.089,WHITE);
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
                for (int i=0; i<3; i++) box(s*.612,-.283+i*.279,.79,.016,.136,.045,0xFFF3BA);
                box(s*.68,.105,.436,.091,.761,.097,DARK);
                for (int end : new int[]{-1,1}) {
                    post(s*.657,end*.617,.038,.244,.045,METAL);
                    post(s*.657,end*.617,.175,.136,.068,DARK);
                    post(s*.657,end*.617,0,.058,.103,RUBBER);
                    box(s*.715,end*.514,.399,.025,.134,.047,0xFF9B13);
                }
            }
        }

        void light() {
            post(0,0,0,.11,.31,INK); post(0,0,0,1.32,.094,METAL);
            shell(0,0,.68,.67,.39,1.21,.059,DARK);
            shell(0,0,1.89,.595,.344,.033,.031,0x536675);
            for (int j=0; j<3; j++) {
                box(0,.207,.799+j*.351,.38,.032,.221,INK);
                box(0,.228,.821+j*.351,.342,.023,.18,DARK);
            }
            box(0,-.204,.72,.58,.04,1.13,INK);
            for (int i=0;i<3;i++) {
                double z = 1.63 - .35*i;
                rod(0,-.21,z,0,-.26,z,.148,i==0 ? 0xff1834 : i==1 ? 0xaa6c23 : 0x287a61);
                // Rounded visors, lit red with the two inactive lenses much darker.
                for (int k=0; k<12; k++) {
                    double a=k*Math.PI/12, b=(k+1)*Math.PI/12;
                    double x=.176*Math.cos(a), h=z+.176*Math.sin(a);
                    double u=.176*Math.cos(b), v=z+.176*Math.sin(b);
                    quad(p(x,-.211,h),p(u,-.211,v),p(u,-.255-.128*Math.sin(b),v),
                            p(x,-.255-.128*Math.sin(a),h),0x29323C);
                }
                if (i==0) rod(-.04,-.26,z+.062,-.04,-.268,z+.062,.032,0xFFA393);
            }
            shell(.436,0,.96,.385,.44,.445,.038,WHITE);
            box(.436,-.113,1.398,.4,.417,.023,METAL);
            box(.436,-.225,1.004,.326,.021,.34,INK);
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
            for (int s : new int[]{-1,1}) {
                rod(1.05*s,0,1.295,.826*s,0,1.643,.039,0x7E96A3);
                box(.56*s,-.349,1.242,.417,.033,.349,DARK);
                box(.56*s,-.237,1.643,.502,.394,.049,METAL);
                post(1.05*s,0,.168,.078,.09,YELLOW);
                box(1.05*s,-.138,1.647,.163,.026,.121,WHITE);
                for (int j=0; j<3; j++) box(.56*s,.193,1.277+j*.103,.327,.023,.037,DARK);
            }
            box(0,0,1.786,2.327,.269,.032,METAL);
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
            // Project the mesh onto the ground. A shorter shadow leaves the adjacent
            // route visible even for poles and gantries. The foot stays on its GPS point.
            double gy = y + p.z*.225;
            double ratio = 4/(8+gy*st);
            p.sx = (float) ((x + p.z*.3)*ratio);
            p.sy = (float) (-gy*ct*ratio);
            scale = Math.min(scale, W*.465/Math.abs(p.u));
            scale = Math.min(scale, W*(p.v > 0 ? .297 : .637)/Math.abs(p.v));
        }
        for (int i=0;i<n;i++) {
            Point p = scene.points.get(i);
            p.u = (float) (W*.5 + p.u*scale); p.v = (float) (W*FOOT + p.v*scale);
            p.sx = (float) (SIZE*.5 + p.sx*scale); p.sy = (float) (SIZE*FOOT + p.sy*scale);
        }
        Arrays.fill(mask, (byte) 0);
        Light light = new Light(cs, sn, ct, st);
        for (int i=0; i<scene.faces.size(); i++) {
            Face face = scene.faces.get(i);
            raster(face, light);
            cast(face);
        }
        soften();
        int[] out = new int[SIZE*SIZE];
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
            for (int x=0;x<SIZE;x++) {
                int pos = 2*(x+y*W);
                int a = pixels[pos], b = pixels[pos+1], c = pixels[pos+W], d = pixels[pos+W+1];
                int count = (a>>>31)+(b>>>31)+(c>>>31)+(d>>>31);
                int ink = 0;
                if (count < 4) {
                    int shadowAlpha = mask[y*SIZE+x]&255;
                    if (shadowAlpha>0) ink = (shadowAlpha<<24) | 0x0B1018;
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

    /** Scan the projected silhouette at half the colour-buffer resolution. */
    private void cast(Face f) {
        Point a = f.a, b = f.b, c = f.c;
        if (a.sy>b.sy) { Point p=a; a=b; b=p; }
        if (b.sy>c.sy) { Point p=b; b=c; c=p; }
        if (a.sy>b.sy) { Point p=a; a=b; b=p; }
        int first = Math.max(4, (int) Math.ceil(a.sy-.5f));
        int last = Math.min(SIZE-4, (int) Math.ceil(c.sy-.5f));
        if (first>=last) return;
        float slope=(c.sx-a.sx)/(c.sy-a.sy);
        float ab = a.sy == b.sy ? 0 : (b.sx-a.sx)/(b.sy-a.sy);
        float bc = b.sy == c.sy ? 0 : (c.sx-b.sx)/(c.sy-b.sy);
        for (int y=first; y<last; y++) {
            float at = y+.5f;
            float u = a.sx + (at-a.sy)*slope;
            float v = at<b.sy ? a.sx+(at-a.sy)*ab : b.sx+(at-b.sy)*bc;
            int lo = Math.max(4, (int) (Math.min(u,v)+.5f));
            int hi = Math.min(SIZE-4, (int) (Math.max(u,v)+.5f));
            if (lo < hi) Arrays.fill(mask,y*SIZE+lo,y*SIZE+hi,(byte) 1);
        }
    }

    private void soften() {
        for (int y=4; y<SIZE-4; y++) {
            int end = (y+1)*SIZE-4;
            for (int i=y*SIZE+4; i<end; i++) {
                soft[i] = (short) (5*mask[i] + 4*(mask[i-1]+mask[i+1]) + 3*(mask[i-2]+mask[i+2])
                        + 2*(mask[i-3]+mask[i+3]) + mask[i-4]+mask[i+4]);
            }
        }
        for (int y=4; y<SIZE-4; y++) {
            int end = (y+1)*SIZE-4;
            for (int i=y*SIZE+4; i<end; i++) {
                int weight = 5*soft[i] + 4*(soft[i-SIZE]+soft[i+SIZE]) + 3*(soft[i-2*SIZE]+soft[i+2*SIZE])
                        + 2*(soft[i-3*SIZE]+soft[i+3*SIZE]) + soft[i-4*SIZE]+soft[i+4*SIZE];
                mask[i] = (byte) (weight*90/625);
            }
        }
    }

    private void raster(Face f, Light light) {
        Point a = f.a, b = f.b, c = f.c;
        float bx = b.u-a.u, by = b.v-a.v, cx = c.u-a.u, cy = c.v-a.v;
        float det = bx*cy - by*cx;
        if (Math.abs(det)<.001f) return;
        int color = f.lit(light);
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
                    pixels[index] = color;
                }
            }
        }
    }
}
