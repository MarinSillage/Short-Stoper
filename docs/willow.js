// Saule — animated weeping willow drawn behind the page.
// A thousand-year-old willow with a bench beneath it; the wind sweeps its
// hanging branches and carries a few leaves away. Pure canvas, no library.
(() => {
    const canvas = document.getElementById("willow");
    if (!canvas || !canvas.getContext) return;
    const ctx = canvas.getContext("2d");
    const reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

    const LEAF_COLORS = ["#9DB98A", "#B5CB9E", "#7E9F6E", "#C7D7B1"];
    const STEM = "rgba(122, 150, 106, 0.55)";
    const BARK = "#6E695C";
    const BENCH = "#7C776B";

    let W = 0, H = 0, dpr = 1, tree = null, leaves = [];

    function rng(seed) {
        let s = seed % 2147483647;
        return () => (s = (s * 16807) % 2147483647) / 2147483647;
    }

    function quad(p0, p1, p2, u) {
        const a = (1 - u) * (1 - u), b = 2 * (1 - u) * u, c = u * u;
        return { x: a * p0.x + b * p1.x + c * p2.x, y: a * p0.y + b * p1.y + c * p2.y };
    }

    function build() {
        dpr = Math.min(window.devicePixelRatio || 1, 2);
        W = window.innerWidth;
        H = window.innerHeight;
        canvas.width = Math.round(W * dpr);
        canvas.height = Math.round(H * dpr);

        const rand = rng(11);
        const mobile = W < 760;
        const S = Math.min(H * 0.92, mobile ? W * 1.05 : W * 0.66) / 640;
        const baseX = mobile ? W * 0.7 : W * 0.74;
        const groundY = H * 0.97;
        const top = { x: baseX + 8 * S, y: groundY - 250 * S };

        const limbs = [];
        [[-0.95, 0.72], [-0.55, 0.86], [-0.18, 0.95], [0.2, 0.9], [0.6, 0.82], [0.98, 0.7]]
            .forEach(([dir, len]) => {
                const L = 250 * S * len;
                limbs.push([
                    top,
                    { x: top.x + dir * L * 0.25, y: top.y - L * 0.85 },
                    { x: top.x + dir * L * 0.9, y: top.y - L * 0.62 }
                ]);
            });

        // Hanging strands start all over a domed crown, so the tree reads as
        // one soft curtain of leaves rather than a few separate branches.
        const crown = { x: top.x - 6 * S, y: top.y - 96 * S, rx: 270 * S, ry: 150 * S };
        const strands = [];
        const count = mobile ? 70 : 120;
        for (let k = 0; k < count; k++) {
            const a = Math.PI + 0.08 + (Math.PI - 0.16) * rand();
            const r = 0.45 + 0.55 * Math.sqrt(rand());
            const x = crown.x + Math.cos(a) * crown.rx * r;
            const y = crown.y + Math.sin(a) * crown.ry * r + 30 * S;
            const reach = groundY - 30 * S - y;
            const depth = rand();
            strands.push({
                x, y,
                len: reach * (0.5 + rand() * 0.42),
                phase: rand() * Math.PI * 2,
                amp: 0.6 + rand() * 0.8,
                out: Math.cos(a) * r,
                depth
            });
        }
        strands.sort((p, q) => p.depth - q.depth);

        tree = { S, baseX, groundY, top, limbs, strands, mobile };
        leaves = Array.from({ length: mobile ? 6 : 12 }, () => newLeaf(rand, true));
    }

    function newLeaf(rand, anywhere) {
        const s = tree.strands[Math.floor(rand() * tree.strands.length)];
        return {
            x: anywhere ? rand() * W : s.x + (rand() - 0.5) * 60 * tree.S,
            y: anywhere ? rand() * H : s.y + rand() * s.len,
            vy: 12 + rand() * 18,
            spin: rand() * Math.PI * 2,
            color: LEAF_COLORS[Math.floor(rand() * LEAF_COLORS.length)]
        };
    }

    // Wind strength 0..1, varying slowly in gusts.
    function gust(t) {
        return 0.55 + 0.3 * Math.sin(t * 0.21) + 0.15 * Math.sin(t * 0.67 + 1.3);
    }

    function drawTrunk() {
        const { S, baseX, groundY, top, limbs } = tree;
        // Soft shadow on the ground.
        ctx.fillStyle = "rgba(110, 105, 92, 0.10)";
        ctx.beginPath();
        ctx.ellipse(baseX - 20 * S, groundY, 260 * S, 16 * S, 0, 0, Math.PI * 2);
        ctx.fill();

        // Old, gnarled trunk with flared roots.
        ctx.fillStyle = BARK;
        ctx.beginPath();
        ctx.moveTo(baseX - 46 * S, groundY);
        ctx.bezierCurveTo(baseX - 22 * S, groundY - 30 * S, baseX - 30 * S, groundY - 120 * S, baseX - 14 * S, top.y + 40 * S);
        ctx.bezierCurveTo(baseX - 8 * S, top.y + 10 * S, top.x - 10 * S, top.y, top.x, top.y - 4 * S);
        ctx.bezierCurveTo(top.x + 14 * S, top.y + 8 * S, baseX + 22 * S, top.y + 50 * S, baseX + 20 * S, groundY - 110 * S);
        ctx.bezierCurveTo(baseX + 18 * S, groundY - 40 * S, baseX + 30 * S, groundY - 14 * S, baseX + 52 * S, groundY);
        ctx.closePath();
        ctx.fill();

        // Limbs, thinning towards their tips.
        ctx.strokeStyle = BARK;
        ctx.lineCap = "round";
        limbs.forEach((limb) => {
            const steps = 10;
            for (let i = 0; i < steps; i++) {
                const a = quad(limb[0], limb[1], limb[2], i / steps);
                const b = quad(limb[0], limb[1], limb[2], (i + 1) / steps);
                ctx.lineWidth = (13 - 11 * (i / steps)) * S;
                ctx.beginPath();
                ctx.moveTo(a.x, a.y);
                ctx.lineTo(b.x, b.y);
                ctx.stroke();
            }
        });
    }

    function drawBench() {
        const { S, baseX, groundY } = tree;
        const x0 = baseX - 230 * S, w = 130 * S;
        ctx.strokeStyle = BENCH;
        ctx.lineCap = "round";
        ctx.lineWidth = 4 * S;
        ctx.beginPath();
        // legs
        ctx.moveTo(x0 + 12 * S, groundY); ctx.lineTo(x0 + 14 * S, groundY - 36 * S);
        ctx.moveTo(x0 + w - 12 * S, groundY); ctx.lineTo(x0 + w - 14 * S, groundY - 36 * S);
        // backrest posts
        ctx.moveTo(x0 + 16 * S, groundY - 36 * S); ctx.lineTo(x0 + 10 * S, groundY - 74 * S);
        ctx.moveTo(x0 + w - 16 * S, groundY - 36 * S); ctx.lineTo(x0 + w - 10 * S, groundY - 74 * S);
        ctx.stroke();
        ctx.lineWidth = 5 * S;
        ctx.beginPath();
        // seat and two back slats
        ctx.moveTo(x0, groundY - 38 * S); ctx.lineTo(x0 + w, groundY - 38 * S);
        ctx.moveTo(x0 + 8 * S, groundY - 60 * S); ctx.lineTo(x0 + w - 8 * S, groundY - 60 * S);
        ctx.moveTo(x0 + 6 * S, groundY - 72 * S); ctx.lineTo(x0 + w - 6 * S, groundY - 72 * S);
        ctx.stroke();
    }

    function drawStrands(t) {
        const { S, strands, mobile } = tree;
        const g = gust(t);
        const spacing = (mobile ? 10 : 7.5) * S;
        const leafLen = 6.5 * S;
        const paths = LEAF_COLORS.map(() => new Path2D());
        const stems = new Path2D();

        strands.forEach((st, idx) => {
            const n = Math.max(6, Math.floor(st.len / spacing));
            let prevX = st.x, prevY = st.y;
            stems.moveTo(st.x, st.y);
            for (let i = 1; i <= n; i++) {
                const s = i / n;
                const wave = Math.sin(t * 1.1 + st.phase + s * 2.6) * 0.55 + Math.sin(t * 0.43 + st.phase * 0.7) * 0.45;
                const sway = (st.amp * wave * (0.35 + 0.65 * g) + g * 1.2) * Math.pow(s, 1.7) * 36 * S;
                // Branches arch outwards first, then fall straight down.
                const x = st.x + st.out * 46 * S * Math.sqrt(s) + sway;
                const y = st.y + st.len * s - Math.abs(sway) * 0.2;
                stems.lineTo(x, y);
                const ang = Math.atan2(y - prevY, x - prevX);
                const a = ang + (i % 2 === 0 ? 0.5 : -0.5);
                const p = paths[(idx * 3 + i) % paths.length];
                p.moveTo(x, y);
                p.lineTo(x + Math.cos(a) * leafLen, y + Math.sin(a) * leafLen);
                prevX = x; prevY = y;
            }
        });

        ctx.strokeStyle = STEM;
        ctx.lineWidth = 0.9 * S;
        ctx.stroke(stems);
        ctx.lineCap = "round";
        ctx.lineWidth = 2.4 * S;
        paths.forEach((p, i) => {
            ctx.strokeStyle = LEAF_COLORS[i];
            ctx.stroke(p);
        });
    }

    function drawFallingLeaves(t, dt) {
        const g = gust(t);
        const rand = Math.random;
        ctx.lineCap = "round";
        ctx.lineWidth = 2.6 * tree.S;
        leaves.forEach((lf, i) => {
            lf.x += (30 + 70 * g) * dt;
            lf.y += lf.vy * dt + Math.sin(t * 2 + i) * 0.4;
            lf.spin += dt * (1.5 + g);
            if (lf.x > W + 20 || lf.y > H + 20) leaves[i] = newLeaf(rand, false);
            const l = 7 * tree.S;
            ctx.strokeStyle = lf.color;
            ctx.beginPath();
            ctx.moveTo(lf.x, lf.y);
            ctx.lineTo(lf.x + Math.cos(lf.spin) * l, lf.y + Math.sin(lf.spin) * l);
            ctx.stroke();
        });
    }

    function frame(t, dt) {
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        ctx.clearRect(0, 0, W, H);
        drawTrunk();
        drawBench();
        drawStrands(t);
        if (!reduceMotion) drawFallingLeaves(t, dt);
    }

    // Full presence at the top of the page, then the tree steps back so the
    // text of each section stays easy to read.
    function fade() {
        const top = window.innerWidth < 760 ? 0.34 : 0.72;
        const low = window.innerWidth < 760 ? 0.14 : 0.2;
        const k = Math.min(1, window.scrollY / (window.innerHeight * 0.9));
        canvas.style.opacity = (top - (top - low) * k).toFixed(3);
    }

    build();
    fade();
    window.addEventListener("scroll", fade, { passive: true });
    window.addEventListener("resize", () => { build(); fade(); if (reduceMotion) frame(0, 0); });

    if (reduceMotion) {
        frame(0, 0);
        return;
    }

    // ~30 fps is plenty for a slow breeze and spares the battery.
    let last = 0;
    function loop(now) {
        requestAnimationFrame(loop);
        // nothing to draw while the intro film covers the page: the phone keeps all its power for the video
        if (document.hidden || now - last < 33 || document.documentElement.classList.contains("intro-on")) return;
        const dt = last ? Math.min((now - last) / 1000, 0.1) : 0;
        last = now;
        frame(now / 1000, dt);
    }
    requestAnimationFrame(loop);

    // Lets a renderer draw a given instant (used to make stills).
    window.__willowFrame = (t) => frame(t, 0);
})();
