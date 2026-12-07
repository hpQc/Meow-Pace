(function (global) {
  'use strict';

  // ---- Minimal 4x4 Matrix Math ----
  const Mat4 = {
    create() {
      return new Float32Array([
        1, 0, 0, 0,
        0, 1, 0, 0,
        0, 0, 1, 0,
        0, 0, 0, 1
      ]);
    },
    perspective(out, fovy, aspect, near, far) {
      const f = 1.0 / Math.tan(fovy / 2);
      const nf = 1 / (near - far);
      out.fill(0);
      out[0] = f / aspect;
      out[5] = f;
      out[10] = (far + near) * nf;
      out[11] = -1;
      out[14] = 2 * far * near * nf;
      return out;
    },
    lookAt(out, eye, center, up) {
      let zx = eye[0] - center[0];
      let zy = eye[1] - center[1];
      let zz = eye[2] - center[2];
      let len = Math.hypot(zx, zy, zz) || 1;
      zx /= len; zy /= len; zz /= len;

      let xx = up[1] * zz - up[2] * zy;
      let xy = up[2] * zx - up[0] * zz;
      let xz = up[0] * zy - up[1] * zx;
      len = Math.hypot(xx, xy, xz) || 1;
      xx /= len; xy /= len; xz /= len;

      const yx = zy * xz - zz * xy;
      const yy = zz * xx - zx * xz;
      const yz = zx * xy - zy * xx;

      out[0] = xx; out[1] = yx; out[2] = zx; out[3] = 0;
      out[4] = xy; out[5] = yy; out[6] = zy; out[7] = 0;
      out[8] = xz; out[9] = yz; out[10] = zz; out[11] = 0;
      out[12] = -(xx * eye[0] + xy * eye[1] + xz * eye[2]);
      out[13] = -(yx * eye[0] + yy * eye[1] + yz * eye[2]);
      out[14] = -(zx * eye[0] + zy * eye[1] + zz * eye[2]);
      out[15] = 1;
      return out;
    },
    multiply(out, a, b) {
      const r = new Float32Array(16);
      for (let i = 0; i < 4; i++) {
        for (let j = 0; j < 4; j++) {
          r[j * 4 + i] =
            a[0 * 4 + i] * b[j * 4 + 0] +
            a[1 * 4 + i] * b[j * 4 + 1] +
            a[2 * 4 + i] * b[j * 4 + 2] +
            a[3 * 4 + i] * b[j * 4 + 3];
        }
      }
      out.set(r);
      return out;
    },
    translate(out, v) {
      const m = Mat4.create();
      m[12] = v[0]; m[13] = v[1]; m[14] = v[2];
      return Mat4.multiply(out, out, m);
    },
    scale(out, v) {
      const m = Mat4.create();
      m[0] = v[0]; m[5] = v[1]; m[10] = v[2];
      return Mat4.multiply(out, out, m);
    },
    rotateX(out, rad) {
      const c = Math.cos(rad);
      const s = Math.sin(rad);
      const m = Mat4.create();
      m[5] = c; m[6] = s; m[9] = -s; m[10] = c;
      return Mat4.multiply(out, out, m);
    },
    rotateY(out, rad) {
      const c = Math.cos(rad);
      const s = Math.sin(rad);
      const m = Mat4.create();
      m[0] = c; m[2] = -s; m[8] = s; m[10] = c;
      return Mat4.multiply(out, out, m);
    },
    rotateZ(out, rad) {
      const c = Math.cos(rad);
      const s = Math.sin(rad);
      const m = Mat4.create();
      m[0] = c; m[1] = s; m[4] = -s; m[5] = c;
      return Mat4.multiply(out, out, m);
    }
  };

  function lerp(a, b, t) { return a + (b - a) * t; }
  function clamp(v, min, max) { return Math.max(min, Math.min(max, v)); }
  function easeOutCubic(t) { return 1 - Math.pow(1 - clamp(t, 0, 1), 3); }
  function easeInOutCubic(t) {
    t = clamp(t, 0, 1);
    return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
  }
  function easeOutBack(t) {
    t = clamp(t, 0, 1);
    const c1 = 1.70158;
    const c3 = c1 + 1;
    return 1 + c3 * Math.pow(t - 1, 3) + c1 * Math.pow(t - 1, 2);
  }

  // ---- Crack-Free Outline Normal Generator ----
  function computeSmoothOutlineNormals(positions, indices) {
    const out = new Float32Array(positions.length);
    const buckets = new Map();

    const keyFor = (i) => {
      const x = Math.round(positions[i * 3] * 1000);
      const y = Math.round(positions[i * 3 + 1] * 1000);
      const z = Math.round(positions[i * 3 + 2] * 1000);
      return `${x},${y},${z}`;
    };

    for (let t = 0; t < indices.length; t += 3) {
      const i0 = indices[t];
      const i1 = indices[t + 1];
      const i2 = indices[t + 2];

      const ax = positions[i0 * 3], ay = positions[i0 * 3 + 1], az = positions[i0 * 3 + 2];
      const bx = positions[i1 * 3], by = positions[i1 * 3 + 1], bz = positions[i1 * 3 + 2];
      const cx = positions[i2 * 3], cy = positions[i2 * 3 + 1], cz = positions[i2 * 3 + 2];

      const abx = bx - ax, aby = by - ay, abz = bz - az;
      const acx = cx - ax, acy = cy - ay, acz = cz - az;
      const nx = aby * acz - abz * acy;
      const ny = abz * acx - abx * acz;
      const nz = abx * acy - aby * acx;

      [i0, i1, i2].forEach((idx) => {
        const k = keyFor(idx);
        let acc = buckets.get(k);
        if (!acc) {
          acc = [0, 0, 0];
          buckets.set(k, acc);
        }
        acc[0] += nx;
        acc[1] += ny;
        acc[2] += nz;
      });
    }

    const count = positions.length / 3;
    for (let i = 0; i < count; i++) {
      const acc = buckets.get(keyFor(i)) || [0, 1, 0];
      const len = Math.hypot(acc[0], acc[1], acc[2]) || 1;
      out[i * 3] = acc[0] / len;
      out[i * 3 + 1] = acc[1] / len;
      out[i * 3 + 2] = acc[2] / len;
    }
    return out;
  }

  // ---- Anime Cel-Illustrated Procedural Textures ----
  function createBambooOuterTextureCanvas() {
    const c = document.createElement('canvas');
    c.width = 512;
    c.height = 512;
    const ctx = c.getContext('2d');

    // Clean luminous anime fresh jade-bamboo / honey-gold bamboo body
    const grad = ctx.createLinearGradient(0, 0, 0, 512);
    grad.addColorStop(0, '#b9d39a');
    grad.addColorStop(0.5, '#8fb872');
    grad.addColorStop(1, '#6d9c55');
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, 512, 512);

    // Top vermilion & gold lacquered rim trim (v = 0..0.08)
    ctx.fillStyle = '#eb4e44';
    ctx.fillRect(0, 0, 512, 24);
    ctx.fillStyle = '#ffe585';
    ctx.fillRect(0, 24, 512, 8);
    ctx.fillStyle = '#47282c';
    ctx.fillRect(0, 32, 512, 4);

    // Subtle cel vertical sheen stripes
    [54, 128, 224, 304, 392, 460].forEach((sx, i) => {
      ctx.fillStyle = i % 2 === 0 ? 'rgba(224, 240, 196, 0.25)' : 'rgba(58, 88, 40, 0.12)';
      ctx.fillRect(sx, 36, 12 + (i % 2) * 6, 440);
    });

    // Crisp anime carved bamboo node bands
    [176, 368].forEach((y) => {
      ctx.fillStyle = '#4c6a34';
      ctx.fillRect(0, y - 4, 512, 7);
      ctx.fillStyle = '#dcecb8';
      ctx.fillRect(0, y + 3, 512, 5);
    });

    // Bottom lacquered foot ring (v = 0.92..1.0)
    ctx.fillStyle = '#47282c';
    ctx.fillRect(0, 474, 512, 4);
    ctx.fillStyle = '#eb4e44';
    ctx.fillRect(0, 478, 512, 34);

    return c;
  }

  function createInnerBambooTextureCanvas() {
    const c = document.createElement('canvas');
    c.width = 128;
    c.height = 128;
    const ctx = c.getContext('2d');
    const g = ctx.createLinearGradient(0, 0, 0, 128);
    g.addColorStop(0, '#6e3d28');
    g.addColorStop(0.55, '#3b1e16');
    g.addColorStop(1, '#21100d');
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, 128, 128);
    return c;
  }

  function createCordTextureCanvas() {
    const c = document.createElement('canvas');
    c.width = 128;
    c.height = 128;
    const ctx = c.getContext('2d');
    ctx.fillStyle = '#f24b44';
    ctx.fillRect(0, 0, 128, 128);
    ctx.strokeStyle = '#fff8ee';
    ctx.lineWidth = 10;
    for (let i = -128; i < 256; i += 28) {
      ctx.beginPath();
      ctx.moveTo(i, 0);
      ctx.lineTo(i + 64, 128);
      ctx.stroke();
    }
    ctx.strokeStyle = '#ffd566';
    ctx.lineWidth = 4;
    for (let i = -114; i < 256; i += 28) {
      ctx.beginPath();
      ctx.moveTo(i, 0);
      ctx.lineTo(i + 64, 128);
      ctx.stroke();
    }
    return c;
  }

  function createShideTextureCanvas() {
    const c = document.createElement('canvas');
    c.width = 128;
    c.height = 128;
    const ctx = c.getContext('2d');
    ctx.fillStyle = '#fffdf8';
    ctx.fillRect(0, 0, 128, 128);
    // Subtle fold tint along edge
    ctx.fillStyle = '#ebe6f5';
    ctx.fillRect(0, 0, 18, 128);
    // Delicate red sacred border
    ctx.fillStyle = '#f0544c';
    ctx.fillRect(114, 0, 6, 128);
    return c;
  }

  function createGoldBellTextureCanvas() {
    const c = document.createElement('canvas');
    c.width = 128;
    c.height = 128;
    const ctx = c.getContext('2d');
    const g = ctx.createLinearGradient(0, 0, 0, 128);
    g.addColorStop(0, '#fff09c');
    g.addColorStop(0.45, '#ffd052');
    g.addColorStop(1, '#e69f28');
    ctx.fillStyle = g;
    ctx.fillRect(0, 0, 128, 128);
    // Bell slit & rim
    ctx.fillStyle = '#47282c';
    ctx.fillRect(28, 86, 72, 12);
    ctx.fillStyle = '#fff8cf';
    ctx.fillRect(0, 56, 128, 8);
    return c;
  }

  function createPlaqueTextureCanvas() {
    const c = document.createElement('canvas');
    c.width = 256;
    c.height = 512;
    const ctx = c.getContext('2d');

    // Warm lacquered wood edge base (left/right edges UV < 0.08 or > 0.92)
    ctx.fillStyle = '#a83c32';
    ctx.fillRect(0, 0, 256, 512);

    // Cream Washi inner plaque face
    ctx.fillStyle = '#fffdf7';
    ctx.fillRect(18, 20, 220, 472);

    // Crisp anime double vermilion border
    ctx.strokeStyle = '#ef483e';
    ctx.lineWidth = 6;
    ctx.strokeRect(26, 28, 204, 456);
    ctx.strokeStyle = '#ffd266';
    ctx.lineWidth = 3;
    ctx.strokeRect(34, 36, 188, 440);

    // Cute 5-petal sakura emblem at top gable
    ctx.save();
    ctx.translate(128, 88);
    ctx.fillStyle = '#ff8aa3';
    for (let i = 0; i < 5; i++) {
      ctx.rotate((Math.PI * 2) / 5);
      ctx.beginPath();
      ctx.ellipse(0, -14, 7, 11, 0, 0, Math.PI * 2);
      ctx.fill();
    }
    ctx.fillStyle = '#ffe585';
    ctx.beginPath();
    ctx.arc(0, 0, 6, 0, Math.PI * 2);
    ctx.fill();
    ctx.restore();

    // Bold stylized calligraphy "御神籤"
    ctx.fillStyle = '#2c1e26';
    ctx.font = 'bold 74px "Hiragino Mincho ProN", "Yu Mincho", "Noto Serif SC", serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ['御', '神', '籤'].forEach((ch, idx) => {
      ctx.fillText(ch, 128, 178 + idx * 86);
    });

    // Red vermilion hanko stamp at bottom
    ctx.fillStyle = '#ef483e';
    ctx.fillRect(98, 422, 60, 40);
    ctx.fillStyle = '#fffdf7';
    ctx.font = 'bold 21px "Hiragino Mincho ProN", serif';
    ctx.fillText('招福', 128, 442);

    return c;
  }

  function createStickTextureCanvas(labelText) {
    const c = document.createElement('canvas');
    c.width = 128;
    c.height = 512;
    const ctx = c.getContext('2d');

    // Clean pale ivory-bamboo flat paddle face
    ctx.fillStyle = '#fff3d6';
    ctx.fillRect(0, 0, 128, 512);
    // Crisp vertical cel border strips
    ctx.fillStyle = '#f5dc9f';
    ctx.fillRect(0, 0, 14, 512);
    ctx.fillRect(114, 0, 14, 512);

    // Vivid anime coral-vermilion spear tip crown (v = 0..0.18)
    const tipGrad = ctx.createLinearGradient(0, 0, 0, 92);
    tipGrad.addColorStop(0, '#ff6464');
    tipGrad.addColorStop(1, '#e83830');
    ctx.fillStyle = tipGrad;
    ctx.fillRect(0, 0, 128, 92);

    // Gold ferrule collar + ink line
    ctx.fillStyle = '#ffd85e';
    ctx.fillRect(0, 92, 128, 14);
    ctx.fillStyle = '#332028';
    ctx.fillRect(0, 106, 128, 4);

    // Small white sakura mark inside red crown
    ctx.fillStyle = '#fff7f8';
    ctx.beginPath();
    ctx.arc(64, 54, 8, 0, Math.PI * 2);
    ctx.fill();

    // Vertical calligraphy along stick shaft
    const chars = (labelText || '御神籤').split('');
    ctx.fillStyle = '#2d1e26';
    ctx.font = 'bold 34px "Hiragino Mincho ProN", "Yu Mincho", "Noto Serif SC", serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    const startY = 178;
    const stepY = Math.min(68, 260 / Math.max(1, chars.length));
    chars.forEach((ch, idx) => {
      ctx.fillText(ch, 64, startY + idx * stepY);
    });

    // Bottom red seal dot
    ctx.fillStyle = '#ef483e';
    ctx.fillRect(48, 456, 32, 24);
    ctx.fillStyle = '#fffdf8';
    ctx.font = 'bold 14px serif';
    ctx.fillText('吉', 64, 468);

    return c;
  }

  // ---- Geometry Builders ----
  function buildLatheMesh(profile, segments) {
    const positions = [];
    const normals = [];
    const uvs = [];
    const indices = [];

    const rings = profile.length;
    for (let r = 0; r < rings; r++) {
      const [rad, y, v] = profile[r];
      const prev = profile[Math.max(0, r - 1)];
      const next = profile[Math.min(rings - 1, r + 1)];
      const dr = next[0] - prev[0];
      const dy = next[1] - prev[1];
      let nr = dy;
      let ny = -dr;
      const nlen = Math.hypot(nr, ny) || 1;
      nr /= nlen;
      ny /= nlen;

      for (let s = 0; s <= segments; s++) {
        const u = s / segments;
        const theta = (u - 0.25) * Math.PI * 2;
        const cos = Math.cos(theta);
        const sin = Math.sin(theta);

        positions.push(rad * cos, y, rad * sin);
        normals.push(nr * cos, ny, nr * sin);
        uvs.push(1.0 - u, v);
      }
    }

    const rowStride = segments + 1;
    for (let r = 0; r < rings - 1; r++) {
      for (let s = 0; s < segments; s++) {
        const a = r * rowStride + s;
        const b = a + 1;
        const c = (r + 1) * rowStride + s;
        const d = c + 1;
        indices.push(a, c, b, b, c, d);
      }
    }

    const posArr = new Float32Array(positions);
    const idxArr = new Uint16Array(indices);
    return {
      positions: posArr,
      normals: new Float32Array(normals),
      outlineNormals: computeSmoothOutlineNormals(posArr, idxArr),
      uvs: new Float32Array(uvs),
      indices: idxArr
    };
  }

  function buildBambooOuterMesh() {
    // Sleek waisted anime bamboo silhouette with flared foot & flared carved rim
    const profile = [
      [0.0, -1.32, 1.0],
      [0.49, -1.32, 0.99],
      [0.51, -1.24, 0.94],
      [0.45, -1.16, 0.91],
      [0.44, -0.72, 0.74],
      [0.485, -0.66, 0.72],
      [0.44, -0.60, 0.69],
      [0.43, 0.22, 0.37],
      [0.475, 0.28, 0.34],
      [0.435, 0.34, 0.31],
      [0.44, 1.12, 0.08],
      [0.495, 1.24, 0.03],
      [0.485, 1.30, 0.01],
      [0.39, 1.31, 0.0],
      [0.37, 1.24, 0.0]
    ];
    return buildLatheMesh(profile, 32);
  }

  function buildBambooInnerMesh() {
    const profile = [
      [0.37, 1.24, 0.0],
      [0.37, 0.22, 0.75],
      [0.0, 0.22, 1.0]
    ];
    return buildLatheMesh(profile, 28);
  }

  function buildCordMesh() {
    const profile = [
      [0.435, 0.76, 1.0],
      [0.50, 0.80, 0.75],
      [0.515, 0.85, 0.5],
      [0.50, 0.90, 0.25],
      [0.435, 0.94, 0.0]
    ];
    return buildLatheMesh(profile, 32);
  }

  function buildBellMesh() {
    // Cute rounded golden Suzu bell centered at origin (r ~0.115)
    const profile = [
      [0.0, -0.11, 1.0],
      [0.08, -0.09, 0.85],
      [0.115, -0.02, 0.58],
      [0.125, 0.0, 0.50],
      [0.115, 0.02, 0.42],
      [0.08, 0.09, 0.15],
      [0.0, 0.11, 0.0]
    ];
    return buildLatheMesh(profile, 20);
  }

  function buildExtrudedPolygonMesh(pts2D, depth, uvMapFn) {
    // pts2D: counter-clockwise array of [x, y] in XY plane, extruded along Z in [-depth, +depth]
    // Computes centroid fan for front (+depth) and back (-depth), plus bevel side quads
    const positions = [];
    const normals = [];
    const uvs = [];
    const indices = [];

    let cx = 0, cy = 0;
    pts2D.forEach(([x, y]) => { cx += x; cy += y; });
    cx /= pts2D.length;
    cy /= pts2D.length;

    const addTri = (p0, p1, p2, n, uv0, uv1, uv2) => {
      const base = positions.length / 3;
      positions.push(...p0, ...p1, ...p2);
      normals.push(...n, ...n, ...n);
      uvs.push(...uv0, ...uv1, ...uv2);
      indices.push(base, base + 1, base + 2);
    };

    const n = pts2D.length;
    for (let i = 0; i < n; i++) {
      const a = pts2D[i];
      const b = pts2D[(i + 1) % n];
      const uvC = uvMapFn(cx, cy, true);
      const uvA = uvMapFn(a[0], a[1], true);
      const uvB = uvMapFn(b[0], b[1], true);

      // Front face (+Z)
      addTri([cx, cy, depth], [a[0], a[1], depth], [b[0], b[1], depth], [0, 0, 1], uvC, uvA, uvB);
      // Back face (-Z)
      addTri([cx, cy, -depth], [b[0], b[1], -depth], [a[0], a[1], -depth], [0, 0, -1], uvC, uvB, uvA);

      // Side wall quad
      const ex = b[0] - a[0];
      const ey = b[1] - a[1];
      const elen = Math.hypot(ex, ey) || 1;
      const sn = [ey / elen, -ex / elen, 0];
      const sUvA = uvMapFn(a[0], a[1], false);
      const sUvB = uvMapFn(b[0], b[1], false);
      addTri([a[0], a[1], depth], [a[0], a[1], -depth], [b[0], b[1], -depth], sn, sUvA, sUvA, sUvB);
      addTri([a[0], a[1], depth], [b[0], b[1], -depth], [b[0], b[1], depth], sn, sUvA, sUvB, sUvB);
    }

    const posArr = new Float32Array(positions);
    const idxArr = new Uint16Array(indices);
    return {
      positions: posArr,
      normals: new Float32Array(normals),
      outlineNormals: computeSmoothOutlineNormals(posArr, idxArr),
      uvs: new Float32Array(uvs),
      indices: idxArr
    };
  }

  function buildPlaqueMesh() {
    // Traditional ema/shrine gable plaque in XY (width 0.44, height 1.04)
    const w = 0.22;
    const topY = 0.54;
    const shoulderY = 0.42;
    const botY = -0.52;
    const pts = [
      [-w, botY],
      [w, botY],
      [w, shoulderY],
      [0, topY],
      [-w, shoulderY]
    ];
    return buildExtrudedPolygonMesh(pts, 0.028, (x, y, isFace) => {
      if (!isFace) return [0.03, 0.5];
      return [(x + w) / (2 * w), (topY - y) / (topY - botY)];
    });
  }

  function buildShideMesh() {
    // 4-step zigzag sacred paper Shide built from crisp convex quads (strict CCW winding)
    const steps = [
      { tl: [-0.032, 0.00], tr: [0.032, 0.00], bl: [-0.014, -0.09], br: [0.048, -0.09] },
      { tl: [-0.014, -0.09], tr: [0.048, -0.09], bl: [-0.044, -0.18], br: [0.016, -0.18] },
      { tl: [-0.044, -0.18], tr: [0.016, -0.18], bl: [-0.010, -0.27], br: [0.050, -0.27] },
      { tl: [-0.010, -0.27], tr: [0.050, -0.27], bl: [-0.046, -0.35], br: [0.014, -0.35] }
    ];
    const d = 0.008;
    const positions = [];
    const normals = [];
    const uvs = [];
    const indices = [];

    const addTri = (p0, p1, p2, n, uv0, uv1, uv2) => {
      const base = positions.length / 3;
      positions.push(...p0, ...p1, ...p2);
      normals.push(...n, ...n, ...n);
      uvs.push(...uv0, ...uv1, ...uv2);
      indices.push(base, base + 1, base + 2);
    };
    const addQuadCCW = (p0, p1, p2, p3, n, uv0, uv1, uv2, uv3) => {
      addTri(p0, p1, p2, n, uv0, uv1, uv2);
      addTri(p0, p2, p3, n, uv0, uv2, uv3);
    };

    steps.forEach((st, idx) => {
      const v0 = idx / steps.length;
      const v1 = (idx + 1) / steps.length;
      // Front (+Z): BL -> BR -> TR -> TL is CCW
      addQuadCCW(
        [st.bl[0], st.bl[1], d], [st.br[0], st.br[1], d],
        [st.tr[0], st.tr[1], d], [st.tl[0], st.tl[1], d],
        [0, 0, 1], [0, v1], [1, v1], [1, v0], [0, v0]
      );
      // Back (-Z): BR -> BL -> TL -> TR is CCW from back
      addQuadCCW(
        [st.br[0], st.br[1], -d], [st.bl[0], st.bl[1], -d],
        [st.tl[0], st.tl[1], -d], [st.tr[0], st.tr[1], -d],
        [0, 0, -1], [1, v1], [0, v1], [0, v0], [1, v0]
      );
      // Left edge (-X)
      addQuadCCW(
        [st.bl[0], st.bl[1], -d], [st.bl[0], st.bl[1], d],
        [st.tl[0], st.tl[1], d], [st.tl[0], st.tl[1], -d],
        [-1, 0, 0], [0, v1], [0, v1], [0, v0], [0, v0]
      );
      // Right edge (+X)
      addQuadCCW(
        [st.br[0], st.br[1], d], [st.br[0], st.br[1], -d],
        [st.tr[0], st.tr[1], -d], [st.tr[0], st.tr[1], d],
        [1, 0, 0], [1, v1], [1, v1], [1, v0], [1, v0]
      );
      if (idx === 0) {
        addQuadCCW(
          [st.tl[0], st.tl[1], d], [st.tr[0], st.tr[1], d],
          [st.tr[0], st.tr[1], -d], [st.tl[0], st.tl[1], -d],
          [0, 1, 0], [0, 0], [1, 0], [1, 0], [0, 0]
        );
      }
      if (idx === steps.length - 1) {
        addQuadCCW(
          [st.bl[0], st.bl[1], -d], [st.br[0], st.br[1], -d],
          [st.br[0], st.br[1], d], [st.bl[0], st.bl[1], d],
          [0, -1, 0], [0, 1], [1, 1], [1, 1], [0, 1]
        );
      }
    });

    const posArr = new Float32Array(positions);
    const idxArr = new Uint16Array(indices);
    return {
      positions: posArr,
      normals: new Float32Array(normals),
      outlineNormals: computeSmoothOutlineNormals(posArr, idxArr),
      uvs: new Float32Array(uvs),
      indices: idxArr
    };
  }

  function buildTasselMesh() {
    // Cute ribbon/tassel strip hanging beneath the bell (strict CCW winding!)
    const pts = [
      [-0.018, 0.0],
      [-0.034, -0.24],
      [0.0, -0.20],
      [0.034, -0.24],
      [0.018, 0.0]
    ];
    return buildExtrudedPolygonMesh(pts, 0.007, (x, y) => [0.5, clamp(-y / 0.25, 0, 1)]);
  }

  function buildStickMesh() {
    // Sleek flat anime bamboo paddle wand with pointed spear/ema crown!
    const w = 0.048;
    const topY = 0.94;
    const shoulderY = 0.78;
    const botY = -0.88;
    const pts = [
      [-w * 0.88, botY],
      [w * 0.88, botY],
      [w, shoulderY],
      [0, topY],
      [-w, shoulderY]
    ];
    return buildExtrudedPolygonMesh(pts, 0.015, (x, y) => [
      clamp((x + w) / (2 * w), 0, 1),
      clamp((topY - y) / (topY - botY), 0, 1)
    ]);
  }

  // ---- 3渲二 Cel-Shading & Inverted-Hull Outline Shaders ----
  const CEL_VERT_SRC = `
    attribute vec3 aPos;
    attribute vec3 aNorm;
    attribute vec2 aUv;

    uniform mat4 uProj;
    uniform mat4 uView;
    uniform mat4 uModel;

    varying vec3 vWorldPos;
    varying vec3 vNormal;
    varying vec2 vUv;

    void main() {
      vec4 wp = uModel * vec4(aPos, 1.0);
      vWorldPos = wp.xyz;
      vNormal = normalize(mat3(uModel) * aNorm);
      vUv = aUv;
      gl_Position = uProj * uView * wp;
    }
  `;

  const CEL_FRAG_SRC = `
    precision mediump float;

    varying vec3 vWorldPos;
    varying vec3 vNormal;
    varying vec2 vUv;

    uniform sampler2D uTex;
    uniform vec3 uCamPos;
    uniform vec3 uAuraColor;
    uniform float uAuraStrength;
    uniform float uFlash;

    void main() {
      vec3 N = normalize(vNormal);
      vec3 V = normalize(uCamPos - vWorldPos);
      vec3 base = texture2D(uTex, vUv).rgb;

      vec3 L = normalize(vec3(-1.4, 2.2, 2.5));
      float ndotl = dot(N, L);

      // Crisp 3-band Cel Shading steps
      float bandHigh = smoothstep(0.42, 0.48, ndotl);
      float bandMid  = smoothstep(-0.08, -0.02, ndotl);

      vec3 shadowTint = base * vec3(0.74, 0.66, 0.80);
      vec3 midTone = base * vec3(1.02, 1.0, 0.98);
      vec3 highTone = min(vec3(1.0), base * vec3(1.16, 1.13, 1.06) + vec3(0.06, 0.05, 0.03));

      vec3 lit = mix(shadowTint, midTone, bandMid);
      lit = mix(lit, highTone, bandHigh);

      // Hard-edged anime specular glint
      vec3 H = normalize(L + V);
      float spec = smoothstep(0.90, 0.94, max(dot(N, H), 0.0));
      lit += vec3(1.0, 0.98, 0.92) * spec * 0.34;

      // Crisp anime Fresnel rim light
      float fresnel = 1.0 - max(dot(N, V), 0.0);
      float rimMask = smoothstep(0.66, 0.72, fresnel);
      vec3 rimCol = mix(vec3(1.0, 0.96, 0.90), uAuraColor, clamp(uAuraStrength * 0.85, 0.25, 1.0));
      lit += rimCol * rimMask * (0.28 + uAuraStrength * 0.95);

      lit += uAuraColor * uAuraStrength * 0.14;
      lit = mix(lit, vec3(1.0, 0.98, 0.92), clamp(uFlash, 0.0, 0.88));

      gl_FragColor = vec4(lit, 1.0);
    }
  `;

  const OUTLINE_VERT_SRC = `
    attribute vec3 aPos;
    attribute vec3 aOutlineNorm;

    uniform mat4 uProj;
    uniform mat4 uView;
    uniform mat4 uModel;
    uniform float uOutlineWidth;

    void main() {
      vec3 worldPos = (uModel * vec4(aPos, 1.0)).xyz;
      vec3 worldNorm = normalize(mat3(uModel) * aOutlineNorm);
      worldPos += worldNorm * uOutlineWidth;
      gl_Position = uProj * uView * vec4(worldPos, 1.0);
    }
  `;

  const OUTLINE_FRAG_SRC = `
    precision mediump float;
    uniform vec3 uOutlineColor;
    void main() {
      gl_FragColor = vec4(uOutlineColor, 1.0);
    }
  `;

  class OmikujiSceneEngine {
    constructor(bgCanvas, glCanvas, fxCanvas) {
      this.bgCanvas = bgCanvas;
      this.glCanvas = glCanvas;
      this.fxCanvas = fxCanvas;
      this.bgCtx = bgCanvas.getContext('2d');
      this.fxCtx = fxCanvas.getContext('2d');

      this.gl = glCanvas.getContext('webgl', { alpha: true, antialias: true, premultipliedAlpha: false }) ||
                glCanvas.getContext('experimental-webgl', { alpha: true, antialias: true });

      this.width = 390;
      this.height = 844;
      this.dpr = Math.min(window.devicePixelRatio || 1, 2);

      this.state = 'IDLE'; // IDLE | SHAKING | FOCUS_CHARGE | STICK_EMERGE | REVEALED
      this.stateTime = 0;
      this.shakeEnergy = 0;
      this.shakeImpulseX = 0;
      this.shakeImpulseZ = 0;

      this.stickCount = 64;
      this.animSpeed = 1.0;
      this.cameraZoomScale = 1.0;
      this.auraRgb = [1.0, 0.84, 0.36];
      this.auraHex = '#ffbe3d';

      this.onStateChange = null;

      this.petals = [];
      this.clouds = [];
      this.sparks = [];
      this.innerSticks = [];

      this._initParticles();
      this._initInnerSticks(22);
      if (this.gl) {
        this._initWebGL();
      }
      this.resize();
      this._lastTs = performance.now();
      this._loop = this._loop.bind(this);
      requestAnimationFrame(this._loop);
    }

    _initParticles() {
      for (let i = 0; i < 26; i++) {
        this.petals.push({
          x: Math.random(),
          y: Math.random(),
          size: 4.5 + Math.random() * 5.5,
          vx: -0.02 - Math.random() * 0.03,
          vy: 0.035 + Math.random() * 0.045,
          rot: Math.random() * Math.PI * 2,
          vrot: (Math.random() - 0.5) * 2.2,
          alpha: 0.55 + Math.random() * 0.4
        });
      }
      this.clouds = [
        { x: 0.18, y: 0.17, scale: 1.0, speed: 0.006 },
        { x: 0.72, y: 0.13, scale: 0.85, speed: 0.0045 },
        { x: 0.46, y: 0.24, scale: 1.15, speed: 0.0035 }
      ];
    }

    _initInnerSticks(visualCount) {
      this.innerSticks = [];
      for (let i = 0; i < visualCount; i++) {
        const angle = (i / visualCount) * Math.PI * 2 + (Math.random() - 0.5) * 0.28;
        const rad = 0.04 + Math.sqrt(Math.random()) * 0.22;
        this.innerSticks.push({
          x: Math.cos(angle) * rad,
          z: Math.sin(angle) * rad,
          baseY: 0.56 + (i % 3) * 0.07 + Math.random() * 0.08,
          tiltX: Math.sin(angle) * 0.14 + (Math.random() - 0.5) * 0.08,
          tiltZ: -Math.cos(angle) * 0.14 + (Math.random() - 0.5) * 0.08,
          rotY: angle + (Math.random() - 0.5) * 0.5,
          phase: Math.random() * Math.PI * 2,
          hop: 0
        });
      }
    }

    setStickCount(count) {
      this.stickCount = clamp(Number(count) || 64, 16, 100);
      const visualCount = clamp(Math.round(this.stickCount * 0.35), 10, 28);
      this._initInnerSticks(visualCount);
    }

    setTuning({ animSpeed, cameraZoomScale }) {
      if (animSpeed !== undefined) this.animSpeed = clamp(Number(animSpeed) || 1, 0.5, 2.0);
      if (cameraZoomScale !== undefined) this.cameraZoomScale = clamp(Number(cameraZoomScale) || 1, 0.6, 1.5);
    }

    setTierVisual(rgb, hex, stickLabel) {
      this.auraRgb = rgb || [1.0, 0.84, 0.36];
      this.auraHex = hex || '#ffbe3d';
      if (this.gl && this.textures && this.textures.heroStick && stickLabel) {
        const canvas = createStickTextureCanvas(stickLabel);
        const gl = this.gl;
        gl.bindTexture(gl.TEXTURE_2D, this.textures.heroStick);
        gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, canvas);
        gl.generateMipmap(gl.TEXTURE_2D);
      }
    }

    resize() {
      const rect = this.glCanvas.parentElement.getBoundingClientRect();
      this.width = Math.max(280, rect.width || 390);
      this.height = Math.max(480, rect.height || 844);
      this.dpr = Math.min(window.devicePixelRatio || 1, 2);

      [this.bgCanvas, this.glCanvas, this.fxCanvas].forEach((canvas) => {
        canvas.width = Math.floor(this.width * this.dpr);
        canvas.height = Math.floor(this.height * this.dpr);
      });

      if (this.gl) {
        this.gl.viewport(0, 0, this.glCanvas.width, this.glCanvas.height);
      }
    }

    _compileShader(type, src) {
      const gl = this.gl;
      const sh = gl.createShader(type);
      gl.shaderSource(sh, src);
      gl.compileShader(sh);
      if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) {
        console.error(gl.getShaderInfoLog(sh));
      }
      return sh;
    }

    _createProgram(vsSrc, fsSrc) {
      const gl = this.gl;
      const vs = this._compileShader(gl.VERTEX_SHADER, vsSrc);
      const fs = this._compileShader(gl.FRAGMENT_SHADER, fsSrc);
      const prog = gl.createProgram();
      gl.attachShader(prog, vs);
      gl.attachShader(prog, fs);
      gl.linkProgram(prog);
      return prog;
    }

    _uploadMesh(mesh) {
      const gl = this.gl;
      const vboPos = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, vboPos);
      gl.bufferData(gl.ARRAY_BUFFER, mesh.positions, gl.STATIC_DRAW);

      const vboNorm = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, vboNorm);
      gl.bufferData(gl.ARRAY_BUFFER, mesh.normals, gl.STATIC_DRAW);

      const vboOutlineNorm = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, vboOutlineNorm);
      gl.bufferData(gl.ARRAY_BUFFER, mesh.outlineNormals, gl.STATIC_DRAW);

      const vboUv = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, vboUv);
      gl.bufferData(gl.ARRAY_BUFFER, mesh.uvs, gl.STATIC_DRAW);

      const ibo = gl.createBuffer();
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, ibo);
      gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, mesh.indices, gl.STATIC_DRAW);

      return { vboPos, vboNorm, vboOutlineNorm, vboUv, ibo, count: mesh.indices.length };
    }

    _uploadTexture(canvas) {
      const gl = this.gl;
      const tex = gl.createTexture();
      gl.bindTexture(gl.TEXTURE_2D, tex);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, canvas);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.REPEAT);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
      gl.generateMipmap(gl.TEXTURE_2D);
      return tex;
    }

    _initWebGL() {
      const gl = this.gl;
      this.celProg = this._createProgram(CEL_VERT_SRC, CEL_FRAG_SRC);
      this.celLocs = {
        aPos: gl.getAttribLocation(this.celProg, 'aPos'),
        aNorm: gl.getAttribLocation(this.celProg, 'aNorm'),
        aUv: gl.getAttribLocation(this.celProg, 'aUv'),
        uProj: gl.getUniformLocation(this.celProg, 'uProj'),
        uView: gl.getUniformLocation(this.celProg, 'uView'),
        uModel: gl.getUniformLocation(this.celProg, 'uModel'),
        uTex: gl.getUniformLocation(this.celProg, 'uTex'),
        uCamPos: gl.getUniformLocation(this.celProg, 'uCamPos'),
        uAuraColor: gl.getUniformLocation(this.celProg, 'uAuraColor'),
        uAuraStrength: gl.getUniformLocation(this.celProg, 'uAuraStrength'),
        uFlash: gl.getUniformLocation(this.celProg, 'uFlash')
      };

      this.outlineProg = this._createProgram(OUTLINE_VERT_SRC, OUTLINE_FRAG_SRC);
      this.outlineLocs = {
        aPos: gl.getAttribLocation(this.outlineProg, 'aPos'),
        aOutlineNorm: gl.getAttribLocation(this.outlineProg, 'aOutlineNorm'),
        uProj: gl.getUniformLocation(this.outlineProg, 'uProj'),
        uView: gl.getUniformLocation(this.outlineProg, 'uView'),
        uModel: gl.getUniformLocation(this.outlineProg, 'uModel'),
        uOutlineWidth: gl.getUniformLocation(this.outlineProg, 'uOutlineWidth'),
        uOutlineColor: gl.getUniformLocation(this.outlineProg, 'uOutlineColor')
      };

      this.meshes = {
        outer: this._uploadMesh(buildBambooOuterMesh()),
        inner: this._uploadMesh(buildBambooInnerMesh()),
        cord: this._uploadMesh(buildCordMesh()),
        plaque: this._uploadMesh(buildPlaqueMesh()),
        shide: this._uploadMesh(buildShideMesh()),
        bell: this._uploadMesh(buildBellMesh()),
        tassel: this._uploadMesh(buildTasselMesh()),
        stick: this._uploadMesh(buildStickMesh())
      };

      this.textures = {
        outer: this._uploadTexture(createBambooOuterTextureCanvas()),
        inner: this._uploadTexture(createInnerBambooTextureCanvas()),
        cord: this._uploadTexture(createCordTextureCanvas()),
        plaque: this._uploadTexture(createPlaqueTextureCanvas()),
        shide: this._uploadTexture(createShideTextureCanvas()),
        bell: this._uploadTexture(createGoldBellTextureCanvas()),
        stick: this._uploadTexture(createStickTextureCanvas('御神籤')),
        heroStick: this._uploadTexture(createStickTextureCanvas('第一番'))
      };

      gl.enable(gl.DEPTH_TEST);
      gl.enable(gl.CULL_FACE);
      gl.clearColor(0, 0, 0, 0);
    }

    _drawCelMesh(mesh, tex, modelMat) {
      const gl = this.gl;
      gl.uniformMatrix4fv(this.celLocs.uModel, false, modelMat);
      gl.activeTexture(gl.TEXTURE0);
      gl.bindTexture(gl.TEXTURE_2D, tex);
      gl.uniform1i(this.celLocs.uTex, 0);

      gl.bindBuffer(gl.ARRAY_BUFFER, mesh.vboPos);
      gl.enableVertexAttribArray(this.celLocs.aPos);
      gl.vertexAttribPointer(this.celLocs.aPos, 3, gl.FLOAT, false, 0, 0);

      gl.bindBuffer(gl.ARRAY_BUFFER, mesh.vboNorm);
      gl.enableVertexAttribArray(this.celLocs.aNorm);
      gl.vertexAttribPointer(this.celLocs.aNorm, 3, gl.FLOAT, false, 0, 0);

      gl.bindBuffer(gl.ARRAY_BUFFER, mesh.vboUv);
      gl.enableVertexAttribArray(this.celLocs.aUv);
      gl.vertexAttribPointer(this.celLocs.aUv, 2, gl.FLOAT, false, 0, 0);

      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, mesh.ibo);
      gl.drawElements(gl.TRIANGLES, mesh.count, gl.UNSIGNED_SHORT, 0);
    }

    _drawOutlineMesh(mesh, modelMat, width) {
      const gl = this.gl;
      gl.uniformMatrix4fv(this.outlineLocs.uModel, false, modelMat);
      gl.uniform1f(this.outlineLocs.uOutlineWidth, width);

      gl.bindBuffer(gl.ARRAY_BUFFER, mesh.vboPos);
      gl.enableVertexAttribArray(this.outlineLocs.aPos);
      gl.vertexAttribPointer(this.outlineLocs.aPos, 3, gl.FLOAT, false, 0, 0);

      gl.bindBuffer(gl.ARRAY_BUFFER, mesh.vboOutlineNorm);
      gl.enableVertexAttribArray(this.outlineLocs.aOutlineNorm);
      gl.vertexAttribPointer(this.outlineLocs.aOutlineNorm, 3, gl.FLOAT, false, 0, 0);

      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, mesh.ibo);
      gl.drawElements(gl.TRIANGLES, mesh.count, gl.UNSIGNED_SHORT, 0);
    }

    // ---- State Transitions ----
    impulseShake(intensity = 0.7, dirX = 0, dirZ = 0) {
      if (this.state === 'FOCUS_CHARGE' || this.state === 'STICK_EMERGE') return;
      if (this.state === 'REVEALED') {
        this.resetToIdle();
      }
      if (this.state === 'IDLE') {
        this._setState('SHAKING');
      }
      this.shakeEnergy = clamp(this.shakeEnergy + intensity * 0.32, 0, 1.2);
      this.shakeImpulseX = clamp(this.shakeImpulseX + dirX, -1.5, 1.5);
      this.shakeImpulseZ = clamp(this.shakeImpulseZ + dirZ, -1.5, 1.5);

      this.innerSticks.forEach((st) => {
        st.hop = Math.max(st.hop, 0.1 + Math.random() * 0.25 * intensity);
      });
    }

    startFocusCharge() {
      if (this.state === 'FOCUS_CHARGE' || this.state === 'STICK_EMERGE') return;
      this._setState('FOCUS_CHARGE');
    }

    triggerStickEmerge() {
      this._setState('STICK_EMERGE');
      this._spawnBurst(0.5, 0.44, 34);
    }

    resetToIdle() {
      this.shakeEnergy = 0;
      this.sparks = [];
      this._setState('IDLE');
    }

    _setState(next) {
      this.state = next;
      this.stateTime = 0;
      if (typeof this.onStateChange === 'function') {
        this.onStateChange(next);
      }
    }

    _spawnBurst(nx, ny, count) {
      for (let i = 0; i < count; i++) {
        const ang = Math.random() * Math.PI * 2;
        const speed = 0.16 + Math.random() * 0.5;
        this.sparks.push({
          x: nx,
          y: ny,
          vx: Math.cos(ang) * speed,
          vy: Math.sin(ang) * speed - 0.08,
          life: 1.0,
          decay: 0.75 + Math.random() * 0.75,
          size: 4 + Math.random() * 6,
          isStar: i % 3 === 0
        });
      }
    }

    _loop(ts) {
      const rawDt = Math.min(0.05, (ts - this._lastTs) / 1000);
      this._lastTs = ts;
      const dt = rawDt * (this.state === 'IDLE' ? 1 : this.animSpeed);
      const tSec = ts / 1000;

      this._update(dt, rawDt, tSec);
      this._drawBackground(tSec);
      this._draw3D(tSec);
      this._drawForegroundFx(tSec);

      requestAnimationFrame(this._loop);
    }

    _update(dt, rawDt, tSec) {
      this.stateTime += dt;

      if (this.state === 'SHAKING') {
        this.shakeEnergy = Math.max(0, this.shakeEnergy - rawDt * 0.55);
        this.shakeImpulseX *= Math.pow(0.05, rawDt);
        this.shakeImpulseZ *= Math.pow(0.05, rawDt);
        if (this.shakeEnergy <= 0.02 && this.stateTime > 0.35) {
          this._setState('IDLE');
        }
      } else {
        this.shakeEnergy = Math.max(0, this.shakeEnergy - rawDt * 1.4);
      }

      this.innerSticks.forEach((st) => {
        st.hop = Math.max(0, st.hop - rawDt * 0.95);
      });

      if (this.state === 'FOCUS_CHARGE' && this.stateTime >= 1.15) {
        this.triggerStickEmerge();
      } else if (this.state === 'STICK_EMERGE' && this.stateTime >= 1.35) {
        this._setState('REVEALED');
      }

      this.clouds.forEach((cl) => {
        cl.x += cl.speed * rawDt;
        if (cl.x > 1.25) cl.x = -0.25;
      });

      this.petals.forEach((p) => {
        p.x += p.vx * rawDt + Math.sin(tSec + p.rot) * 0.005 * rawDt;
        p.y += p.vy * rawDt;
        p.rot += p.vrot * rawDt;
        if (p.y > 1.06) {
          p.y = -0.05;
          p.x = Math.random() * 1.1;
        }
        if (p.x < -0.06) p.x = 1.05;
      });

      for (let i = this.sparks.length - 1; i >= 0; i--) {
        const sp = this.sparks[i];
        sp.x += sp.vx * rawDt;
        sp.y += sp.vy * rawDt;
        sp.vy += 0.24 * rawDt;
        sp.life -= sp.decay * rawDt;
        if (sp.life <= 0) this.sparks.splice(i, 1);
      }
    }

    _drawAnimeCloud(ctx, cx, cy, scale, w) {
      ctx.save();
      ctx.translate(cx, cy);
      ctx.scale(scale, scale);
      const r = w * 0.075;
      ctx.fillStyle = 'rgba(186, 224, 255, 0.72)';
      ctx.beginPath();
      ctx.ellipse(0, r * 0.25, r * 1.9, r * 0.52, 0, 0, Math.PI * 2);
      ctx.fill();
      ctx.fillStyle = 'rgba(255, 255, 255, 0.9)';
      ctx.beginPath();
      ctx.arc(-r * 0.75, 0, r * 0.65, 0, Math.PI * 2);
      ctx.arc(0, -r * 0.22, r * 0.85, 0, Math.PI * 2);
      ctx.arc(r * 0.82, 0.04 * r, r * 0.6, 0, Math.PI * 2);
      ctx.fill();
      ctx.restore();
    }

    _drawBackground(tSec) {
      const ctx = this.bgCtx;
      const w = this.bgCanvas.width;
      const h = this.bgCanvas.height;
      ctx.clearRect(0, 0, w, h);

      const skyGrad = ctx.createLinearGradient(0, 0, 0, h);
      skyGrad.addColorStop(0, '#6bb8ff');
      skyGrad.addColorStop(0.42, '#b6e2ff');
      skyGrad.addColorStop(0.72, '#ffeef3');
      skyGrad.addColorStop(1, '#fff8f2');
      ctx.fillStyle = skyGrad;
      ctx.fillRect(0, 0, w, h);

      const sunGrad = ctx.createRadialGradient(w * 0.5, h * 0.36, w * 0.03, w * 0.5, h * 0.36, w * 0.6);
      sunGrad.addColorStop(0, 'rgba(255, 255, 240, 0.92)');
      sunGrad.addColorStop(0.45, 'rgba(255, 232, 198, 0.35)');
      sunGrad.addColorStop(1, 'rgba(255, 232, 198, 0)');
      ctx.fillStyle = sunGrad;
      ctx.fillRect(0, 0, w, h);

      this.clouds.forEach((cl) => {
        this._drawAnimeCloud(ctx, cl.x * w, cl.y * h, cl.scale, w);
      });

      ctx.fillStyle = 'rgba(246, 200, 214, 0.55)';
      ctx.beginPath();
      ctx.moveTo(0, h * 0.68);
      ctx.quadraticCurveTo(w * 0.28, h * 0.57, w * 0.62, h * 0.66);
      ctx.quadraticCurveTo(w * 0.85, h * 0.71, w, h * 0.62);
      ctx.lineTo(w, h);
      ctx.lineTo(0, h);
      ctx.closePath();
      ctx.fill();

      ctx.save();
      const cx = w * 0.5;
      const ty = h * 0.29;
      const tw = w * 0.70;
      ctx.lineWidth = 2 * this.dpr;
      ctx.strokeStyle = 'rgba(92, 34, 42, 0.42)';

      ctx.fillStyle = '#f26a5e';
      ctx.fillRect(cx - tw * 0.30, ty + h * 0.025, w * 0.042, h * 0.38);
      ctx.fillRect(cx + tw * 0.258, ty + h * 0.025, w * 0.042, h * 0.38);

      ctx.fillStyle = '#ff7d70';
      ctx.fillRect(cx - tw * 0.43, ty + h * 0.065, tw * 0.86, h * 0.017);

      ctx.fillStyle = '#eb5549';
      ctx.beginPath();
      ctx.moveTo(cx - tw * 0.56, ty);
      ctx.quadraticCurveTo(cx, ty + h * 0.026, cx + tw * 0.56, ty);
      ctx.lineTo(cx + tw * 0.52, ty + h * 0.026);
      ctx.quadraticCurveTo(cx, ty + h * 0.048, cx - tw * 0.52, ty + h * 0.026);
      ctx.closePath();
      ctx.fill();
      ctx.stroke();

      ctx.fillStyle = '#4f3a46';
      ctx.beginPath();
      ctx.moveTo(cx - tw * 0.57, ty - h * 0.008);
      ctx.quadraticCurveTo(cx, ty + h * 0.018, cx + tw * 0.57, ty - h * 0.008);
      ctx.lineTo(cx + tw * 0.56, ty + h * 0.003);
      ctx.quadraticCurveTo(cx, ty + h * 0.027, cx - tw * 0.56, ty + h * 0.003);
      ctx.closePath();
      ctx.fill();
      ctx.restore();

      const floorGrad = ctx.createLinearGradient(0, h * 0.66, 0, h);
      floorGrad.addColorStop(0, '#f5e9df');
      floorGrad.addColorStop(1, '#e7d5cb');
      ctx.fillStyle = floorGrad;
      ctx.fillRect(0, h * 0.67, w, h * 0.33);

      [0.13, 0.87].forEach((lxRatio, idx) => {
        const sway = Math.sin(tSec * 1.6 + idx * 2) * w * 0.01;
        const lx = w * lxRatio + sway;
        const ly = h * 0.24;

        ctx.save();
        ctx.strokeStyle = '#63464f';
        ctx.lineWidth = 1.5 * this.dpr;
        ctx.beginPath();
        ctx.moveTo(lx, 0);
        ctx.lineTo(lx, ly - w * 0.042);
        ctx.stroke();

        const glow = ctx.createRadialGradient(lx, ly, 2, lx, ly, w * 0.14);
        glow.addColorStop(0, 'rgba(255, 224, 150, 0.72)');
        glow.addColorStop(1, 'rgba(255, 224, 150, 0)');
        ctx.fillStyle = glow;
        ctx.beginPath();
        ctx.arc(lx, ly, w * 0.14, 0, Math.PI * 2);
        ctx.fill();

        ctx.fillStyle = '#fff5e4';
        ctx.strokeStyle = '#d94d43';
        ctx.lineWidth = 2 * this.dpr;
        ctx.beginPath();
        ctx.ellipse(lx, ly, w * 0.032, w * 0.045, 0, 0, Math.PI * 2);
        ctx.fill();
        ctx.stroke();
        ctx.fillStyle = '#3b2b33';
        ctx.fillRect(lx - w * 0.02, ly - w * 0.049, w * 0.04, w * 0.01);
        ctx.fillRect(lx - w * 0.02, ly + w * 0.04, w * 0.04, w * 0.01);
        ctx.restore();
      });

      this.petals.forEach((p) => {
        ctx.save();
        ctx.translate(p.x * w, p.y * h);
        ctx.rotate(p.rot);
        ctx.fillStyle = `rgba(255, 175, 198, ${p.alpha})`;
        const sz = p.size * this.dpr;
        ctx.beginPath();
        ctx.moveTo(0, -sz);
        ctx.quadraticCurveTo(sz * 0.85, -sz * 0.15, 0, sz);
        ctx.quadraticCurveTo(-sz * 0.85, -sz * 0.15, 0, -sz);
        ctx.fill();
        ctx.restore();
      });

      let dimAlpha = 0;
      if (this.state === 'FOCUS_CHARGE') {
        dimAlpha = 0.72 * easeOutCubic(this.stateTime / 0.7);
      } else if (this.state === 'STICK_EMERGE' || this.state === 'REVEALED') {
        dimAlpha = 0.76;
      }
      if (dimAlpha > 0.01) {
        const gachaBg = ctx.createRadialGradient(w * 0.5, h * 0.44, w * 0.08, w * 0.5, h * 0.44, w * 0.85);
        gachaBg.addColorStop(0, `rgba(48, 34, 88, ${dimAlpha * 0.82})`);
        gachaBg.addColorStop(1, `rgba(18, 12, 42, ${dimAlpha * 0.96})`);
        ctx.fillStyle = gachaBg;
        ctx.fillRect(0, 0, w, h);
      }
    }

    _draw3D(tSec) {
      const gl = this.gl;
      if (!gl) return;

      gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);

      const aspect = this.glCanvas.width / this.glCanvas.height;
      const proj = Mat4.create();
      Mat4.perspective(proj, (42 * Math.PI) / 180, aspect, 0.1, 40.0);

      let camPos = [0, 1.15, 5.2];
      let camTarget = [0, 0.05, 0];
      let cylPos = [0, -0.08, 0];
      let cylRotX = 0.14;
      let cylRotY = Math.sin(tSec * 0.7) * 0.15;
      let cylRotZ = 0;
      let auraStrength = 0.06;
      let flashVal = 0;

      if (this.state === 'SHAKING') {
        const freq = 26;
        const amp = Math.min(1, this.shakeEnergy);
        cylPos[0] = Math.sin(tSec * freq) * 0.14 * amp + this.shakeImpulseX * 0.18;
        cylPos[1] = -0.08 + Math.abs(Math.sin(tSec * freq * 0.8)) * 0.16 * amp;
        cylPos[2] = this.shakeImpulseZ * 0.12;
        cylRotZ = Math.sin(tSec * freq) * 0.22 * amp;
        cylRotX = 0.26 + Math.cos(tSec * freq * 0.9) * 0.15 * amp;
        camPos = [0, 1.35, 4.95];
        auraStrength = 0.22 * amp;
      } else if (this.state === 'FOCUS_CHARGE') {
        const p = easeInOutCubic(this.stateTime / 1.15);
        const zoom = this.cameraZoomScale;
        camPos = [0, lerp(1.25, 2.25, p), lerp(5.1, 3.05 / zoom, p)];
        camTarget = [0, lerp(0.1, 0.92, p), 0];
        cylRotX = lerp(0.18, 0.42, p) + Math.sin(tSec * 42) * 0.02 * p;
        cylRotY = lerp(0.1, 0.0, p);
        cylRotZ = Math.sin(tSec * 38) * 0.025 * p;
        auraStrength = lerp(0.2, 1.05, p);
      } else if (this.state === 'STICK_EMERGE' || this.state === 'REVEALED') {
        const p = this.state === 'REVEALED' ? 1.0 : easeOutCubic(this.stateTime / 1.35);
        const zoom = this.cameraZoomScale;
        camPos = [0, lerp(2.25, 0.65, p), lerp(3.05 / zoom, 3.95, p)];
        camTarget = [0, lerp(0.92, 0.42, p), 0];
        cylPos = [0, lerp(-0.08, -0.82, p), lerp(0, -0.85, p)];
        cylRotX = lerp(0.42, 0.95, Math.min(1, p * 1.4));
        cylRotY = 0;
        auraStrength = lerp(1.05, 0.65, p);
        flashVal = this.state === 'STICK_EMERGE' ? Math.max(0, 0.72 - this.stateTime * 1.65) : 0;
      } else {
        cylPos[1] = -0.08 + Math.sin(tSec * 1.6) * 0.04;
      }

      const view = Mat4.create();
      Mat4.lookAt(view, camPos, camTarget, [0, 1, 0]);

      const cylMat = Mat4.create();
      Mat4.translate(cylMat, cylPos);
      Mat4.rotateX(cylMat, cylRotX);
      Mat4.rotateZ(cylMat, cylRotZ);
      Mat4.rotateY(cylMat, cylRotY);

      // Raised 3D Plaque mounted on front of cylinder
      const plaqueMat = new Float32Array(cylMat);
      Mat4.translate(plaqueMat, [0, -0.22, 0.455]);

      // Dynamic charm swing during shake/idle
      const charmSway = Math.sin(tSec * 3.1) * 0.05 + (this.state === 'SHAKING' ? Math.sin(tSec * 28) * 0.25 * this.shakeEnergy : 0);

      // Golden Suzu bell & ribbon tassels at front knot
      const bellMat = new Float32Array(cylMat);
      Mat4.translate(bellMat, [0, 0.68, 0.54]);
      Mat4.rotateZ(bellMat, charmSway * 0.9);

      const tasselLMat = new Float32Array(bellMat);
      Mat4.translate(tasselLMat, [-0.05, -0.07, 0]);
      Mat4.rotateZ(tasselLMat, -0.24 + charmSway * 0.7);

      const tasselRMat = new Float32Array(bellMat);
      Mat4.translate(tasselRMat, [0.05, -0.07, 0]);
      Mat4.rotateZ(tasselRMat, 0.24 + charmSway * 0.7);

      // Left & Right 3D Shide sacred paper charms
      const shideLMat = new Float32Array(cylMat);
      Mat4.translate(shideLMat, [-0.36, 0.78, 0.35]);
      Mat4.rotateY(shideLMat, -0.62);
      Mat4.rotateZ(shideLMat, -0.08 + charmSway);

      const shideRMat = new Float32Array(cylMat);
      Mat4.translate(shideRMat, [0.36, 0.78, 0.35]);
      Mat4.rotateY(shideRMat, 0.62);
      Mat4.rotateZ(shideRMat, 0.08 + charmSway);

      const stickTransforms = this.innerSticks.map((st) => {
        const m = new Float32Array(cylMat);
        const hopOffset = st.hop + (this.state === 'SHAKING' ? Math.abs(Math.sin(tSec * 22 + st.phase)) * 0.24 * this.shakeEnergy : 0);
        Mat4.translate(m, [st.x, st.baseY + hopOffset, st.z]);
        Mat4.rotateX(m, st.tiltX);
        Mat4.rotateZ(m, st.tiltZ);
        Mat4.rotateY(m, st.rotY);
        return m;
      });

      let heroMat = null;
      if (this.state === 'STICK_EMERGE' || this.state === 'REVEALED') {
        const p = this.state === 'REVEALED' ? 1.0 : easeOutBack(this.stateTime / 1.1);
        heroMat = Mat4.create();
        const sy = lerp(0.55, 0.34, p) + (this.state === 'REVEALED' ? Math.sin(tSec * 2.4) * 0.035 : 0);
        const sz = lerp(-0.1, 1.22, clamp(p, 0, 1.05));
        Mat4.translate(heroMat, [0, sy, sz]);
        Mat4.rotateX(heroMat, lerp(0.95, -0.05, clamp(p, 0, 1)));
        Mat4.rotateY(heroMat, lerp(0, Math.PI * 2, clamp(p, 0, 1)) + (this.state === 'REVEALED' ? Math.sin(tSec * 1.1) * 0.14 : 0));
        Mat4.scale(heroMat, [1.35, 0.94, 1.35]);
      }

      // ---- Pass 1: Crack-Free Inverted-Hull Cel Ink Outlines ----
      gl.useProgram(this.outlineProg);
      gl.cullFace(gl.FRONT);
      gl.uniformMatrix4fv(this.outlineLocs.uProj, false, proj);
      gl.uniformMatrix4fv(this.outlineLocs.uView, false, view);
      gl.uniform3fv(this.outlineLocs.uOutlineColor, new Float32Array([0.19, 0.11, 0.15]));

      this._drawOutlineMesh(this.meshes.outer, cylMat, 0.022);
      this._drawOutlineMesh(this.meshes.cord, cylMat, 0.018);
      this._drawOutlineMesh(this.meshes.plaque, plaqueMat, 0.015);
      this._drawOutlineMesh(this.meshes.bell, bellMat, 0.014);
      this._drawOutlineMesh(this.meshes.tassel, tasselLMat, 0.008);
      this._drawOutlineMesh(this.meshes.tassel, tasselRMat, 0.008);
      this._drawOutlineMesh(this.meshes.shide, shideLMat, 0.009);
      this._drawOutlineMesh(this.meshes.shide, shideRMat, 0.009);
      stickTransforms.forEach((m) => this._drawOutlineMesh(this.meshes.stick, m, 0.009));
      if (heroMat) {
        this._drawOutlineMesh(this.meshes.stick, heroMat, 0.012);
      }

      // ---- Pass 2: 3-Band Stepped Toon Shading ----
      gl.useProgram(this.celProg);
      gl.cullFace(gl.BACK);
      gl.uniformMatrix4fv(this.celLocs.uProj, false, proj);
      gl.uniformMatrix4fv(this.celLocs.uView, false, view);
      gl.uniform3fv(this.celLocs.uCamPos, new Float32Array(camPos));
      gl.uniform3fv(this.celLocs.uAuraColor, new Float32Array(this.auraRgb));
      gl.uniform1f(this.celLocs.uAuraStrength, auraStrength);
      gl.uniform1f(this.celLocs.uFlash, flashVal);

      this._drawCelMesh(this.meshes.outer, this.textures.outer, cylMat);
      this._drawCelMesh(this.meshes.inner, this.textures.inner, cylMat);
      this._drawCelMesh(this.meshes.cord, this.textures.cord, cylMat);
      this._drawCelMesh(this.meshes.plaque, this.textures.plaque, plaqueMat);
      this._drawCelMesh(this.meshes.bell, this.textures.bell, bellMat);
      this._drawCelMesh(this.meshes.tassel, this.textures.cord, tasselLMat);
      this._drawCelMesh(this.meshes.tassel, this.textures.cord, tasselRMat);
      this._drawCelMesh(this.meshes.shide, this.textures.shide, shideLMat);
      this._drawCelMesh(this.meshes.shide, this.textures.shide, shideRMat);
      stickTransforms.forEach((m) => this._drawCelMesh(this.meshes.stick, this.textures.stick, m));

      if (heroMat) {
        gl.uniform1f(this.celLocs.uAuraStrength, 1.0);
        this._drawCelMesh(this.meshes.stick, this.textures.heroStick, heroMat);
      }
    }

    _drawFourPointStar(ctx, x, y, r, color, alpha) {
      ctx.save();
      ctx.translate(x, y);
      ctx.globalAlpha = alpha;
      ctx.fillStyle = color;
      ctx.beginPath();
      ctx.moveTo(0, -r);
      ctx.quadraticCurveTo(r * 0.15, -r * 0.15, r, 0);
      ctx.quadraticCurveTo(r * 0.15, r * 0.15, 0, r);
      ctx.quadraticCurveTo(-r * 0.15, r * 0.15, -r, 0);
      ctx.quadraticCurveTo(-r * 0.15, -r * 0.15, 0, -r);
      ctx.closePath();
      ctx.fill();
      ctx.restore();
    }

    _drawForegroundFx(tSec) {
      const ctx = this.fxCtx;
      const w = this.fxCanvas.width;
      const h = this.fxCanvas.height;
      ctx.clearRect(0, 0, w, h);

      if (this.state === 'FOCUS_CHARGE' || this.state === 'STICK_EMERGE' || this.state === 'REVEALED') {
        const cx = w * 0.5;
        const cy = this.state === 'FOCUS_CHARGE' ? h * 0.44 : h * 0.42;
        let intensity = 1;
        if (this.state === 'FOCUS_CHARGE') {
          intensity = easeInOutCubic(this.stateTime / 1.1);
        } else if (this.state === 'REVEALED') {
          intensity = 0.72;
        }

        ctx.save();
        ctx.globalCompositeOperation = 'screen';

        const rg = ctx.createRadialGradient(cx, cy, 4, cx, cy, w * 0.52);
        rg.addColorStop(0, this.auraHex + 'cc');
        rg.addColorStop(0.35, this.auraHex + '44');
        rg.addColorStop(1, 'rgba(0,0,0,0)');
        ctx.globalAlpha = intensity * 0.85;
        ctx.fillStyle = rg;
        ctx.fillRect(0, 0, w, h);

        const rayCount = 12;
        ctx.translate(cx, cy);
        ctx.rotate(tSec * 0.55);
        for (let i = 0; i < rayCount; i++) {
          ctx.rotate((Math.PI * 2) / rayCount);
          const rayGrad = ctx.createLinearGradient(0, 0, w * 0.65, 0);
          rayGrad.addColorStop(0, this.auraHex + 'aa');
          rayGrad.addColorStop(1, 'rgba(0,0,0,0)');
          ctx.fillStyle = rayGrad;
          ctx.beginPath();
          ctx.moveTo(0, 0);
          ctx.lineTo(w * 0.65, -w * 0.04);
          ctx.lineTo(w * 0.65, w * 0.04);
          ctx.closePath();
          ctx.fill();
        }
        ctx.restore();

        if (this.state === 'FOCUS_CHARGE') {
          const p = clamp(this.stateTime / 1.15, 0, 1);
          const r = w * lerp(0.36, 0.14, easeOutCubic(p));
          ctx.save();
          ctx.translate(cx, cy);
          ctx.rotate(-tSec * 1.4);
          ctx.strokeStyle = this.auraHex;
          ctx.globalAlpha = 0.45 + p * 0.55;
          ctx.lineWidth = 2.5 * this.dpr;
          ctx.beginPath();
          ctx.arc(0, 0, r, 0, Math.PI * 2);
          ctx.stroke();

          ctx.beginPath();
          for (let i = 0; i < 8; i++) {
            const ang = (i / 8) * Math.PI * 2;
            const px = Math.cos(ang) * r * 0.84;
            const py = Math.sin(ang) * r * 0.84;
            if (i === 0) ctx.moveTo(px, py);
            else ctx.lineTo(px, py);
          }
          ctx.closePath();
          ctx.stroke();
          ctx.restore();

          ctx.save();
          ctx.strokeStyle = 'rgba(255, 255, 255, ' + (0.28 * p) + ')';
          ctx.lineWidth = 2 * this.dpr;
          for (let i = 0; i < 18; i++) {
            const ang = (i / 18) * Math.PI * 2 + Math.sin(tSec * 12 + i) * 0.04;
            const r1 = w * (0.36 + (i % 3) * 0.05);
            const r2 = w * 0.72;
            ctx.beginPath();
            ctx.moveTo(cx + Math.cos(ang) * r1, cy + Math.sin(ang) * r1);
            ctx.lineTo(cx + Math.cos(ang) * r2, cy + Math.sin(ang) * r2);
            ctx.stroke();
          }
          ctx.restore();
        }
      }

      this.sparks.forEach((sp) => {
        const a = clamp(sp.life, 0, 1);
        if (sp.isStar) {
          this._drawFourPointStar(ctx, sp.x * w, sp.y * h, sp.size * 1.9 * this.dpr, '#ffffff', a);
        } else {
          ctx.save();
          ctx.globalCompositeOperation = 'screen';
          ctx.globalAlpha = a;
          ctx.fillStyle = this.auraHex;
          ctx.beginPath();
          ctx.arc(sp.x * w, sp.y * h, sp.size * this.dpr, 0, Math.PI * 2);
          ctx.fill();
          ctx.restore();
        }
      });
    }
  }

  global.OmikujiSceneEngine = OmikujiSceneEngine;
})(window);
