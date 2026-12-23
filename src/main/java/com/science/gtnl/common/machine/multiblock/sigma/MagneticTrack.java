package com.science.gtnl.common.machine.multiblock.sigma;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.joml.Quaterniond;
import org.joml.Vector3d;

import com.gtnllib.utils.Vec3d;

public class MagneticTrack {

    public static final Vec3d BOUNDS = new Vec3d(16, 8, 16);
    public static final double GATE_RADIUS = 1.35;
    private static final Vec3d FORWARD = new Vec3d(0, 0, 1);
    private static final double DT = 0.005;
    private static final int SEGMENTS = 48;
    private static final double MIDPOINT = Math.cos(Math.PI / SEGMENTS);
    private static final double SEGMENT_PAIR = 4 * Math.sin(Math.PI / SEGMENTS);
    private static final double[] COS = new double[SEGMENTS / 2];

    static {
        for (int i = 0; i < COS.length; i++) {
            double angle = (i + 0.5) * 2 * Math.PI / SEGMENTS;
            COS[i] = Math.cos(angle);
        }
    }

    private MagneticTrack() {}

    public enum Kind {
        FIELD,
        COIL,
        WIRE
    }

    public record Generator(Kind kind, Vec3d center, Vec3d angles, double strength, double radius, boolean paid) {

        public Quaterniond rotation() {
            return new Quaterniond()
                .rotationZYX(Math.toRadians(angles.z()), Math.toRadians(angles.y()), Math.toRadians(angles.x()));
        }

        public Vec3d direction() {
            if (angles.equals(Vec3d.ZERO)) return FORWARD;
            Vector3d normal = rotation().transformPositiveZ(new Vector3d());
            return new Vec3d(normal.x, normal.y, normal.z);
        }

        public Vec3d rotated(int axis, double degrees) {
            Quaterniond q = rotation();
            double angle = Math.toRadians(degrees);
            switch (axis) {
                case 0 -> q.rotateLocalX(angle);
                case 1 -> q.rotateLocalY(angle);
                case 2 -> q.rotateLocalZ(angle);
                default -> throw new IllegalArgumentException("Invalid rotation axis");
            }
            Vector3d euler = q.getEulerAnglesZYX(new Vector3d());
            return new Vec3d(degrees(euler.x), degrees(euler.y), degrees(euler.z));
        }

        private static double degrees(double radians) {
            return Math.round(Math.toDegrees(radians) * 1000) / 1000.0;
        }

        public double energy() {
            double s = strength;
            return s * s * switch (kind) {
                case FIELD -> radius * radius * radius / 100.0;
                case COIL -> radius / 4.0;
                case WIRE -> 0.25;
            };
        }

        private boolean accumulate(Vector3d point, Vector3d field, Vec3d direction) {
            double x = point.x() - center.x(), y = point.y() - center.y(), z = point.z() - center.z();
            double s = strength;
            double distance2 = x * x + y * y + z * z;
            double nx = direction.x(), ny = direction.y(), nz = direction.z();
            if (kind == Kind.FIELD) {
                if (distance2 < radius * radius) field.add(s * nx, s * ny, s * nz);
                return true;
            }

            double w = nx * x + ny * y + nz * z;
            double rho2 = Math.max(0, distance2 - w * w);
            if (kind == Kind.WIRE) {
                if (rho2 < 0.14 * 0.14) return false;
                double k = 2 * s / (rho2 + 1e-6);
                field.add(k * (ny * z - nz * y), k * (nz * x - nx * z), k * (nx * y - ny * x));
                return true;
            }

            // Integrate opposite coil segments together in the radial plane.
            double rho = Math.sqrt(rho2);
            if ((rho - radius) * (rho - radius) + w * w < 0.14 * 0.14) return false;
            double mid = radius * MIDPOINT;
            double dl = radius * SEGMENT_PAIR * s;
            double radial = 0, axial = 0;
            double base = distance2 + mid * mid + 1e-4;
            for (double cos : COS) {
                double r2 = base - 2 * mid * rho * cos;
                double k = dl / (r2 * Math.sqrt(r2));
                radial += k * cos * w;
                axial += k * (mid - rho * cos);
            }
            double k = rho < 1e-8 ? 0 : radial / rho;
            axial -= k * w;
            field.add(k * x + axial * nx, k * y + axial * ny, k * z + axial * nz);
            return true;
        }
    }

    public record Box(Vec3d center, Vec3d half) {

        public double entry(Vec3d start, Vec3d delta) {
            return entry(start.x(), start.y(), start.z(), delta.x(), delta.y(), delta.z());
        }

        private double entry(double x, double y, double z, double dx, double dy, double dz) {
            double first = 0, last = 1;
            for (int i = 0; i < 3; i++) {
                double offset = component(center, i) - (i == 0 ? x : i == 1 ? y : z);
                double radius = component(half, i), step = i == 0 ? dx : i == 1 ? dy : dz;
                if (step == 0) {
                    if (Math.abs(offset) > radius) return Double.POSITIVE_INFINITY;
                    continue;
                }
                double a = (offset - radius) / step, b = (offset + radius) / step;
                first = Math.max(first, Math.min(a, b));
                last = Math.min(last, Math.max(a, b));
                if (first > last) return Double.POSITIVE_INFINITY;
            }
            return first;
        }

        private static double component(Vec3d v, int axis) {
            return axis == 0 ? v.x() : axis == 1 ? v.y() : v.z();
        }
    }

    public record Settings(int target, int rings, int walls, boolean flexible) {

        public Settings {
            if (target < 0 || target > 100 || rings < -1 || rings > 2 || walls < -1 || walls > 5)
                throw new IllegalArgumentException("Invalid puzzle settings");
        }

        public int level() {
            return Math.round(target / 20f);
        }
    }

    /** A prepared field is shared by trajectory integration and the client vector lattice. */
    public static class Field {

        private final double ambient;
        private final Generator[] sources;
        private final Vec3d[] directions;

        public Field(Puzzle puzzle, List<Generator> generators) {
            ambient = puzzle.ambient();
            sources = generators.toArray(Generator[]::new);
            directions = new Vec3d[sources.length];
            for (int i = 0; i < sources.length; i++) directions[i] = sources[i].direction();
        }

        public boolean sample(Vector3d point, Vector3d result) {
            result.set(0, ambient, 0);
            for (int i = 0; i < sources.length; i++) {
                if (!sources[i].accumulate(point, result, directions[i])) return false;
            }
            return true;
        }
    }

    public record Puzzle(Vec3d start, Box target, List<Vec3d> gates, List<Box> noise, double ambient, double parEnergy,
        List<Generator> reference, double gateRadius) {

        public double obstruction(Vec3d eye, Vec3d delta) {
            double first = Double.POSITIVE_INFINITY;
            for (int i = 0; i < noise.size(); i++) first = Math.min(
                first,
                noise.get(i)
                    .entry(eye, delta));
            return first;
        }
    }

    public record Route(List<Vec3d> points, int passed, String status, int score, double seconds, double span,
        double missDistance, int precision, int attemptBonus) {

        public static final Route BASE = new Route(List.of(), 0, "idle", 0, 0, 0, Double.NaN, 0, 0);

        public Route forAttempt(int number) {
            int bonus = Math.max(0, 4 - Math.max(1, number));
            if (score == 0 || bonus == attemptBonus) return this;
            return new Route(
                points,
                passed,
                status,
                score - attemptBonus + bonus,
                seconds,
                span,
                missDistance,
                precision,
                bonus);
        }

        public int autonomousSpeedPercent() {
            return 10_000 + 200 * score;
        }

        public long computation(int nanites, int nodes) {
            return (32L * score * nanites * nodes + 99) / 100;
        }

        public int naniteCap() {
            return 61_440 + 1024 * ((60 * score + 50) / 100);
        }

        public int speedPercent() {
            return 10_000 + 300 * score;
        }

        public int storageLitresPerEU() {
            return 1_000 + 30 * score;
        }

        public int freeContaminants() {
            // A single-input recipe can share a network with the rest of its seven-member family.
            return 6 + (4 * score + 50) / 100;
        }

        public int tolerance() {
            return freeContaminants() + 3;
        }

        public int powerPercent() {
            return 80 - (40 * score + 50) / 100;
        }

        public String grade() {
            return score >= 85 ? "Σ" : score >= 68 ? "S" : score >= 48 ? "A" : score > 0 ? "B" : "—";
        }
    }

    public static boolean inside(Vec3d v) {
        return Math.abs(v.x()) <= BOUNDS.x() && Math.abs(v.y()) <= BOUNDS.y() && Math.abs(v.z()) <= BOUNDS.z();
    }

    /** Generate a path with a legal, grid-aligned source before placing the constraints. */
    public static Puzzle generate(long seed, Settings settings) {
        int difficulty = settings.level();
        int rings = settings.rings() < 0 ? difficulty / 2 : settings.rings();
        int walls = settings.walls() < 0 ? difficulty : settings.walls();
        Random random = new Random(seed);
        int sign = random.nextBoolean() ? 1 : -1;
        int z = random.nextInt(13) - 6;
        Vec3d start = new Vec3d(-13, -4 * sign, z);
        Generator source = new Generator(
            Kind.FIELD,
            new Vec3d(random.nextInt(4) - 6, start.y(), z),
            Vec3d.ZERO,
            -sign * (17 + random.nextInt(4) + difficulty) / 100.0,
            4,
            false);
        List<Generator> reference = new ArrayList<>(2);
        reference.add(source);
        if (difficulty >= 4) {
            reference.add(
                new Generator(
                    Kind.FIELD,
                    new Vec3d(4, 0, z),
                    Vec3d.ZERO,
                    sign * (15 + random.nextInt(8)) / 100.0,
                    4,
                    false));
        }
        double ambient = (random.nextBoolean() ? 1 : -1) * settings.target() * 0.00025;
        double par = reference.stream()
            .mapToDouble(Generator::energy)
            .sum();
        Puzzle open = new Puzzle(
            start,
            new Box(new Vec3d(12, 0, 0), new Vec3d(0.1, 8, 16)),
            List.of(),
            List.of(),
            ambient,
            par,
            List.of(),
            GATE_RADIUS);
        List<Vec3d> path = trace(open, reference, false).points();
        List<Vec3d> gates = new ArrayList<>();
        if (rings >= 1) gates.add(path.get(path.size() * 4 / 10));
        if (rings >= 2) gates.add(path.get(path.size() * 7 / 10));
        List<Box> noise = new ArrayList<>();
        for (int i = 0; i < walls; i++) {
            Vec3d p = path.get(path.size() * (21 + i * 14) / 100);
            int side = i % 2 == 0 ? sign : -sign;
            // Leave enough clearance for the entire reference segment across the width of the wall.
            if (Math.abs(p.y() + 4.25 * side) > BOUNDS.y()) side = -side;
            noise.add(new Box(p.add(0, 2.9 * side, random.nextDouble() - 0.5), new Vec3d(0.9, 1.35, 2.5)));
        }
        Vec3d target = path.get(path.size() - 1);
        double half = (settings.flexible() ? 1.65 : 1.15) - settings.target() * 0.003;
        return new Puzzle(
            start,
            new Box(target, new Vec3d(half, half, half)),
            List.copyOf(gates),
            List.copyOf(noise),
            ambient,
            par,
            List.copyOf(reference),
            settings.flexible() ? 1.9 : GATE_RADIUS);
    }

    /** Boris rotation preserves speed. Intersect the complete step before accepting a gate or receiver hit. */
    public static Route trace(Puzzle puzzle, List<Generator> generators) {
        return trace(puzzle, generators, true);
    }

    private static Route trace(Puzzle puzzle, List<Generator> generators, boolean measure) {
        List<Vec3d> points = new ArrayList<>(256);
        Vector3d p = new Vector3d(
            puzzle.start()
                .x(),
            puzzle.start()
                .y(),
            puzzle.start()
                .z());
        points.add(puzzle.start());
        Vector3d v = new Vector3d(4, 0, 0), t = new Vector3d(), w = new Vector3d();
        Field field = new Field(puzzle, generators);
        int passed = 0;
        double min = p.y(), max = min;
        String status = "timeout";
        double elapsed = 0;
        int hit = 0, routePoints = 0;
        double nearest = Double.POSITIVE_INFINITY, closestTime = 0;
        int closestIndex = 0;
        Vector3d closest = null;
        Box receiver = puzzle.target();
        Vec3d center = receiver.center();
        for (int i = 1; i <= 3200; i++) {
            if (!field.sample(p, t)) {
                status = "body";
                break;
            }
            t.mul(DT * 0.5);
            v.cross(t, w)
                .add(v);
            v.fma(2 / (1 + t.lengthSquared()), w.cross(t));
            double dx = v.x * DT, dy = v.y * DT, dz = v.z * DT;
            double wall = Double.POSITIVE_INFINITY;
            for (int j = 0; j < puzzle.noise()
                .size(); j++) {
                Box box = puzzle.noise()
                    .get(j);
                if (Math.abs(
                    p.x - box.center()
                        .x())
                    > box.half()
                        .x() + Math.abs(dx))
                    continue;
                wall = Math.min(wall, box.entry(p.x, p.y, p.z, dx, dy, dz));
            }
            double target = hit == 0 ? receiver.entry(p.x, p.y, p.z, dx, dy, dz) : 0;
            double end = Math.min(1, Math.min(wall, target));
            if (passed < puzzle.gates()
                .size() && dx != 0) {
                Vec3d gate = puzzle.gates()
                    .get(passed);
                double f = (gate.x() - p.x) / dx;
                if (f >= 0 && f <= end) {
                    double y = p.y + f * dy - gate.y(), z = p.z + f * dz - gate.z();
                    if (y * y + z * z <= puzzle.gateRadius() * puzzle.gateRadius()) passed++;
                }
            }
            if (measure && hit == 0
                && target <= 1
                && target < wall
                && passed == puzzle.gates()
                    .size()) {
                hit = i;
                double energy = 0;
                for (int k = 0; k < generators.size(); k++) energy += generators.get(k)
                    .energy();
                double difficulty = Math.min(
                    64,
                    passed * 13 + puzzle.noise()
                        .size() * 6
                        + Math.min(
                            9,
                            Math.abs(
                                center.y() - puzzle.start()
                                    .y()))
                        + Math.abs(puzzle.ambient()) * 120);
                double quality = passed * 6 + Math.min(12, (max - min) * 2.2)
                    + Math.min(10, i * DT * 1.7)
                    + (energy <= puzzle.parEnergy() * 1.15 ? 6 : 2);
                int extra = Math.max(
                    0,
                    generators.size() - 3
                        - puzzle.noise()
                            .size() / 2);
                routePoints = Math
                    .max(1, (int) Math.round(0.85 * Math.min(100, (difficulty + quality) / (1 + extra * 0.35))));
            }
            if (hit != 0 && measure) {
                // Project the centre onto each clipped segment during the first pass through the receiver.
                double exit = Math.min(1, wall);
                exit = Math.min(
                    exit,
                    exitFraction(
                        p.x - center.x(),
                        dx,
                        receiver.half()
                            .x()));
                exit = Math.min(
                    exit,
                    exitFraction(
                        p.y - center.y(),
                        dy,
                        receiver.half()
                            .y()));
                exit = Math.min(
                    exit,
                    exitFraction(
                        p.z - center.z(),
                        dz,
                        receiver.half()
                            .z()));
                double dot = (center.x() - p.x) * dx + (center.y() - p.y) * dy + (center.z() - p.z) * dz;
                double f = Math.max(target, Math.min(exit, dot / (dx * dx + dy * dy + dz * dz)));
                double x = p.x + f * dx, y = p.y + f * dy, z = p.z + f * dz;
                double distance = centerDistanceSquared(center, x, y, z);
                if (distance < nearest) {
                    nearest = distance;
                    closestTime = (i - 1 + f) * DT;
                    closestIndex = points.size();
                    if (closest == null) closest = new Vector3d();
                    closest.set(x, y, z);
                }
                if (exit < 1 || nearest < 1e-18 || i - hit >= 300) break;
                p.add(dx, dy, dz);
                if (i % 6 == 0) points.add(new Vec3d(p.x, p.y, p.z));
                continue;
            }
            elapsed = (i - 1 + end) * DT;
            p.add(dx * end, dy * end, dz * end);
            if (Math.abs(p.x) > BOUNDS.x() || Math.abs(p.y) > BOUNDS.y() || Math.abs(p.z) > BOUNDS.z()) {
                status = "escape";
                break;
            }
            min = Math.min(min, p.y());
            max = Math.max(max, p.y());
            if (i % 6 == 0 || target <= 1 || wall <= 1) points.add(new Vec3d(p.x, p.y, p.z));
            if (wall <= 1 && wall <= target) {
                status = "noise";
                break;
            }
            if (target <= 1) {
                status = "skipped";
                break;
            }
        }
        if (closest == null)
            return new Route(List.copyOf(points), passed, status, 0, elapsed, max - min, Double.NaN, 0, 0);
        points.subList(closestIndex, points.size())
            .clear();
        points.add(new Vec3d(closest.x, closest.y, closest.z));
        double distance = Math.sqrt(nearest);
        double radius = receiver.half()
            .length();
        int precision = (int) Math.round(12 * Math.max(0, 1 - distance / radius));
        return new Route(
            List.copyOf(points),
            passed,
            "hit",
            routePoints + precision + 3,
            closestTime,
            max - min,
            distance,
            precision,
            3);
    }

    private static double exitFraction(double offset, double step, double half) {
        return step == 0 ? Double.POSITIVE_INFINITY : (Math.copySign(half, step) - offset) / step;
    }

    private static double centerDistanceSquared(Vec3d center, double x, double y, double z) {
        double dx = center.x() - x, dy = center.y() - y, dz = center.z() - z;
        return dx * dx + dy * dy + dz * dz;
    }
}
