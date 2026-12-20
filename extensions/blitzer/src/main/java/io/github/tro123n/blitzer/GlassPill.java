package io.github.tro123n.blitzer;

/**
 * Android Views port of BitChord's GlassSelectionPill.kt, revision 7fea3d11.
 * The upstream motion derives from liquid_glass_easy 4.3.4, Copyright (c)
 * 2025 Ahmed Gamil (MIT). See licenses/liquid-glass-easy-MIT.txt.
 * Positions here are physical pixels rather than logical tab indices. This
 * preserves RTL layout and Maps' actual hit targets. No allocations per tick.
 */
final class GlassPill {
    private static final class Spring {
        double value, velocity;

        void snap(double x) { value=x; velocity=0; }

        void advance(double target,double dt,double stiffness,double damping) {
            for(double left=dt;left>0;) {
                double step=Math.min(left,1.0/240);
                velocity+=(stiffness*(target-value)-damping*velocity)*step;
                value+=velocity*step;
                left-=step;
            }
        }

        void lift(double target,double dt,double stiffness,double damping) {
            advance(target,dt,stiffness,damping);
            if(Math.abs(value-target)<.0008 && Math.abs(velocity)<.01) snap(target);
        }
    }

    private final Spring travel=new Spring(), x=new Spring(), y=new Spring(), material=new Spring();
    private double target,from,sign,easedSign,handover=1,squash,clock;
    private boolean held,lifted;
    // 0.3 s including a 240 Hz display. Use screen dp for acceleration.
    private final double[] positions=new double[80], times=new double[80];
    private int head,count;

    boolean held() { return held; }
    boolean still() {
        return held && Math.abs(travel.value-target)<.05 && x.value==1 && y.value==1 &&
                material.value==1 && handover==0 && Math.abs(squash)<.0005;
    }
    float position() {return (float)travel.value;}
    float liftX() {return (float)x.value;}
    float liftY() {return (float)y.value;}
    float presence() {return (float)(1-handover);}
    float material() {return (float)Math.min(1,Math.max(0,material.value));}
    float rim() {return material()*Math.max(0,(presence()-.45f)/.55f);}
    float deviation() {return (float)visibleSquash();}

    private double visibleSquash() {
        return squash*(1-Math.abs(easedSign))-easedSign*Math.abs(squash);
    }

    void reset(float pos) {
        travel.snap(pos); target=from=pos;
        x.snap(0);y.snap(0);material.snap(0);
        held=lifted=false;handover=1;
        sign=easedSign=clock=squash=0;
        head=count=0;
    }

    void dragTo(float pos) {
        if(!held) {
            held=lifted=true;
            travel.velocity=sign=0;
        }
        target=pos;
    }

    void animateTo(float pos) {
        if(!held && target==pos) return;
        if(held) travel.velocity=0;
        held=false;lifted=true;
        from=travel.value;
        target=pos;
        sign=Math.signum(target-from);
    }

    boolean advance(double dt,float stepPx,float density) {
        if(dt<0 || !Double.isFinite(dt)) return true;
        if(dt>.5 && !held) { reset((float)target);return false; }
        dt=Math.min(.5,dt);
        clock+=dt;
        boolean arrived=false;
        if(held) {
            travel.value+=(target-travel.value)*(1-Math.exp(-dt/.05));
        } else {
            travel.advance(target,dt,280,31.4);
            arrived=Math.abs(target-travel.value)<.003*stepPx && Math.abs(travel.velocity)<.05*stepPx;
            if(arrived) travel.snap(target);
            if(arrived || Math.abs(target-travel.value)<=.08*Math.abs(target-from)) lifted=false;
        }

        double up=lifted?1:0;
        x.lift(up,dt,250,19);
        y.lift(up,dt,250,22.1);
        material.lift(up,dt,1000,63.3);
        double h=1-up;
        handover+=(h-handover)*(1-Math.exp(-dt/(lifted?.05:.09)));
        if(Math.abs(h-handover)<.002) handover=h;
        if(easedSign==0) easedSign=sign;
        else if(sign!=easedSign) {
            easedSign+=(sign-easedSign)*(1-Math.exp(-dt/.25));
            if(Math.abs(easedSign-sign)<.01) easedSign=sign;
        }
        track(travel.value/density,dt);
        // Like GlassPillMotion.tick, settle on the deformation after the
        // direction change. The raw acceleration can outlive the visible rim.
        if(arrived && x.value==0 && y.value==0 && material.value==0 &&
                handover==1 && Math.abs(visibleSquash())<.0005) {
            reset((float)target);
            return false;
        }
        return true;
    }

    private void track(double position,double dt) {
        int n=positions.length;
        while(count>0 && (count==n || times[head]<clock-.3)) {
            head=(head+1)%n;count--;
        }
        int end=(head+count++)%n;
        positions[end]=position;
        times[end]=clock;
        double lastV=0,lastT=0,acc=0;
        int valid=0;
        for(int i=1;i<count;i++) {
            int a=(head+i-1)%n,b=(a+1)%n;
            double seconds=times[b]-times[a];
            if(seconds<=0) continue;
            double v=(positions[b]-positions[a])/seconds;
            double t=(times[a]+times[b])/2;
            if(valid>0 && t>lastT) acc+=(v-lastV)/(t-lastT);
            lastV=v;lastT=t;valid++;
        }
        double raw=valid<2?0:Math.min(.12,Math.max(-.12,acc*.00007/(valid-1)));
        squash+=(raw-squash)*Math.min(1,dt/.18);
    }
}
