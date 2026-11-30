package app.landscapeclock;

/** Pure maths for the swipe-between-faces gesture. No Android classes, so it can be unit-tested on a JVM. */
final class PagerMath {
    /** Fraction of the screen width a drag must cover to complete the swipe. */
    static final float COMMIT_FRACTION = 0.28f;

    private PagerMath() {}

    /** Side the neighbouring page sits on for a drag offset: +1 = right (finger moving left), -1 = left. */
    static int dirFor(float offset) {
        return offset < 0f ? 1 : (offset > 0f ? -1 : 0);
    }

    /** Index of the face next to {@code face} in direction {@code dir}, wrapping around. */
    static int neighbour(int face, int dir, int count) {
        int n = face + (dir >= 0 ? 1 : -1);
        return ((n % count) + count) % count;
    }

    /** Translation of the neighbour page, given the current page's translation. */
    static float neighbourOffset(float offset, int dir, float width) {
        return offset + (dir >= 0 ? width : -width);
    }

    /** True when letting go should finish the swipe rather than spring back. */
    static boolean shouldCommit(float offset, float velocityX, float width, float flingVelocity) {
        float dist = Math.abs(offset);
        if (dist < 1f) return false;
        float along = velocityX * offset; // > 0: still moving the way the page already went
        if (Math.abs(velocityX) >= flingVelocity) {
            if (along > 0f) return dist > width * 0.03f;
            if (along < 0f) return false;
        }
        return dist >= width * COMMIT_FRACTION;
    }

    /** Where the current page should end up: off-screen when committing, home otherwise. */
    static float targetOffset(boolean commit, int dir, float width) {
        return commit ? -dir * width : 0f;
    }

    /** Settle animation length in ms: shorter for flicks and for little remaining distance. */
    static long settleMillis(float from, float to, float velocityX, float width) {
        float remaining = Math.abs(to - from);
        float frac = width <= 0f ? 1f : Math.min(1f, remaining / width);
        float ms = 140f + 180f * frac;
        float speed = Math.abs(velocityX);
        if (speed > 0f && (to - from) * velocityX > 0f) {
            float byVelocity = remaining / speed * 1000f * 1.2f;
            ms = Math.min(ms, Math.max(110f, byVelocity));
        }
        return (long) Math.max(110f, Math.min(340f, ms));
    }
}
