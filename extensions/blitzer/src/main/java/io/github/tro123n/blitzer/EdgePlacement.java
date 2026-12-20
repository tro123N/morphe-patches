package io.github.tro123n.blitzer;

import java.util.ArrayList;
import java.util.List;

/** A snapshot of usable window bounds and the controls on top of the map. All coordinates
 * are window pixels. Candidate x positions stay at the outer edges. There is deliberately
 * no "move left until it fits" step that could park the card on the route. */
final class EdgePlacement {
    final int left, top, right, bottom, gap;
    private final int centreL, centreT, centreR, centreB;
    private final List<int[]> controls;
    private final boolean guidance;

    static final class Position {
        final int x, y;
        Position(int x, int y) { this.x=x; this.y=y; }
    }

    EdgePlacement(int left, int top, int right, int bottom, int gap, boolean guidance, List<int[]> controls) {
        this.left = left;
        this.right = right;
        this.top = top;
        this.bottom = bottom;
        this.gap = Math.max(0, gap);
        this.controls = controls;
        this.guidance = guidance;
        int w = right-left, h = bottom-top;
        // Leave the guidance cursor and the stretch of road ahead clear. A large card can
        // still sit just under the manoeuvre panel or above the bottom sheet.
        centreL = left + Math.round(.42f*w);
        centreR = right - Math.round(.42f*w);
        centreT = top + Math.round(.35f*h);
        centreB = top + Math.round(.75f*h);
    }

    private boolean route(int x, int w) {
        return guidance && x < centreR && x+w > centreL;
    }

    boolean free(int x, int y, int w, int h, boolean protectRoute) {
        if (w<=0 || h<=0 || x<left || x+w>right || y<top || y+h>bottom) return false;
        if (protectRoute && route(x,w) && y<centreB && y+h>centreT) return false;
        for (int[] r : controls) {
            if (r[2]+gap>x && x+w+gap>r[0] && r[3]+gap>y && y+h+gap>r[1]) return false;
        }
        return true;
    }

    private int nearest(int x, int y, int w, int h, boolean protectRoute) {
        if (free(x,y,w,h,protectRoute)) return y;
        List<int[]> spans = new ArrayList<>();
        if (protectRoute && route(x,w)) spans.add(new int[]{centreT,centreB});
        for (int[] r : controls) if (r[2]+gap>x && x+w+gap>r[0]) spans.add(new int[]{r[1]-gap,r[3]+gap});
        return CardBrain.clearTop(y,h,top,bottom,spans,0);
    }

    /** Keep a manual position while unobstructed. When blocked use the closest end of the
     * same edge before changing sides. There is no automatic candidate in the middle. */
    Position choose(int homeX, int homeY, int w, int h, boolean manual, boolean protectRoute) {
        if (w<=0 || h<=0 || right-left<w || bottom-top<h) return null;
        if (manual && free(homeX,homeY,w,h,protectRoute)) return new Position(homeX,homeY);
        boolean preferRight = homeX*2+w >= left+right;
        int limit = Math.max(gap, Math.min(2*gap,(right-left)/12));
        int a = preferRight ? right-w : left, b = preferRight ? left : right-w;
        if (Math.abs(homeX-a) <= limit && homeX>=left && homeX+w<=right) a=homeX;
        int first = nearest(a,homeY,w,h,protectRoute);
        if (first != CardBrain.NOWHERE) return new Position(a,first);
        int second = nearest(b,homeY,w,h,protectRoute);
        return second == CardBrain.NOWHERE ? null : new Position(b,second);
    }

    // A folded button may have escaped to the opposite edge. Its translated
    // position is deliberately not the anchor for the next expansion.
    private int rightAnchor(int homeX,int width) {
        int x=right-width;
        return homeX<=x && homeX>=Math.max(left,x-gap) ? homeX : x;
    }

    /** Highest safe slot on the right, then the other edge only if all right
     * slots are too short. Retain the inset of the normal 10 dp anchor. */
    Position expanded(int homeX,int w,int h,boolean protectRoute) {
        if(w<=0 || h<=0 || w>right-left || h>bottom-top) return null;
        int x=rightAnchor(homeX,w);
        int y=nearest(x,top,w,h,protectRoute);
        if(y!=CardBrain.NOWHERE) return new Position(x,y);
        y=nearest(left,top,w,h,protectRoute);
        return y==CardBrain.NOWHERE ? null : new Position(left,y);
    }

    /** Space below a fixed status row for a scrollable actions list. Reserve
     * the first usable opening before growing the list across any controls. */
    int rightSpace(int homeX,int w,int minHeight,boolean protectRoute) {
        if(w<=0 || minHeight<=0 || w>right-left || minHeight>bottom-top) return 0;
        int x=rightAnchor(homeX,w);
        int y=nearest(x,top,w,minHeight,protectRoute);
        if(y==CardBrain.NOWHERE) return 0;
        int limit=bottom;
        if(protectRoute && route(x,w) && y<centreT) limit=centreT;
        for(int[] r:controls) {
            if(r[2]+gap>x && x+w+gap>r[0] && r[1]-gap>=y) limit=Math.min(limit,r[1]-gap);
        }
        return limit-y;
    }

    /** Last resort for an active alert when both edges are completely crowded. Minimise
     * occluded area at all obstacle boundaries, keeping the card inside the safe window. */
    Position leastOverlap(int homeX, int homeY, int w, int h) {
        int near = homeX*2+w >= left+right ? right-w : left;
        int other = near == left ? right-w : left;
        long best = Long.MAX_VALUE;
        Position choice = null;
        for (int side : new int[]{near,other}) {
            int x = Math.max(left, side);
            for (int i=-5; i<controls.size()*2; i++) {
                int target;
                if (i<0) target = i==-5 ? homeY : i==-4 ? top : i==-3 ? bottom-h : i==-2 ? centreT-h : centreB;
                else {
                    int[] r = controls.get(i>>1);
                    target = (i&1)==0 ? r[1]-gap-h : r[3]+gap;
                }
                int y = Math.max(top,Math.min(bottom-h,target));
                long score = route(x,w) ? overlap(x,y,w,h,centreL,centreT,centreR,centreB) : 0;
                for (int[] r : controls) score += 4*overlap(x,y,w,h,r[0],r[1],r[2],r[3]);
                score = score*16 + Math.abs(y-homeY);
                if (score < best) {
                    best = score;
                    choice = new Position(x,y);
                }
            }
        }
        return choice;
    }

    private static long overlap(int x,int y,int w,int h,int x0,int y0,int x1,int y1) {
        return (long)Math.max(0,Math.min(x+w,x1)-Math.max(x,x0)) * Math.max(0,Math.min(y+h,y1)-Math.max(y,y0));
    }
}
