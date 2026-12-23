/**
 * IPC-2581 在线浏览用的轻量解析器。
 *
 * <p>把 IPC-2581 XML 解析成 Canvas 好画的归一化模型：板框、铜层/钻孔层图元、
 * 器件外框与焊盘、逻辑网络。解析器不依赖 DOM/浏览器 API，既跑在浏览器里，
 * 也能在 Node 单测里直接喂 XML 字符串。
 *
 * <p>支持的图形元素按 IPC-2581 常见输出（Cadence ipc2581_out）覆盖：
 * Polyline / Line / Arc / Polygon / Contour / RectCenter / RectRound / Circle /
 * Pad（StandardPrimitiveRef / UserPrimitiveRef / PadStackDef）/ Hole。
 * 不认识的元素记在 skipped 计数里，不假装渲染完整。
 */

const UNIT_TO_MM = {
  MILLIMETER: 1,
  MILLIMETERS: 1,
  MM: 1,
  INCH: 25.4,
  INCHES: 25.4,
  MIL: 0.0254,
  MICRON: 0.001,
  MICRONS: 0.001,
  UM: 0.001,
  METER: 1000,
  METERS: 1000,
};

/** 图层没有 DictionaryColor 时的兜底色（白底上可读） */
const FALLBACK_LAYER_COLORS = {
  TOP: '#d94b4b',
  BOTTOM: '#2f7ed8',
  SILKSCREEN_TOP: '#c7a500',
  SILKSCREEN_BOTTOM: '#c7a500',
  SOLDERMASK_TOP: '#7a9e3a',
  SOLDERMASK_BOTTOM: '#7a9e3a',
  DRILL: '#5b6470',
};
const INNER_COLORS = ['#3a9b6f', '#c58b2c', '#8e6bc9', '#2a9da8', '#b85a8c'];

// ==================== 极简 XML 解析 ====================

function decodeEntities(text) {
  if (!text || text.indexOf('&') < 0) return text || '';
  return text.replace(/&(#x[0-9a-fA-F]+|#\d+|amp|lt|gt|quot|apos);/g, (whole, body) => {
    if (body[0] === '#') {
      const code = body[1] === 'x' || body[1] === 'X'
        ? parseInt(body.slice(2), 16)
        : parseInt(body.slice(1), 10);
      return Number.isFinite(code) ? String.fromCodePoint(code) : whole;
    }
    switch (body) {
      case 'amp': return '&';
      case 'lt': return '<';
      case 'gt': return '>';
      case 'quot': return '"';
      case 'apos': return "'";
      default: return whole;
    }
  });
}

function localName(rawName) {
  const idx = rawName.indexOf(':');
  return idx >= 0 ? rawName.slice(idx + 1) : rawName;
}

/**
 * 解析 XML 为轻量节点树 { name, attrs, children, text }。
 * name 已去掉命名空间前缀；只保留元素结构，足够 IPC-2581 使用。
 */
export function parseXmlLite(xmlText) {
  if (typeof xmlText !== 'string' || !xmlText.trim()) {
    throw new Error('IPC-2581 文件内容为空');
  }
  const documentNode = { name: '#document', attrs: {}, children: [], text: '' };
  const stack = [documentNode];
  const text = xmlText.charCodeAt(0) === 0xFEFF ? xmlText.slice(1) : xmlText;
  const n = text.length;
  let i = 0;
  let guard = 0;

  while (i < n && guard++ < 5_000_000) {
    const lt = text.indexOf('<', i);
    if (lt < 0) {
      const tail = text.slice(i);
      if (tail.trim()) stack[stack.length - 1].text += decodeEntities(tail);
      break;
    }
    if (lt > i) {
      const chunk = text.slice(i, lt);
      if (chunk.trim()) stack[stack.length - 1].text += decodeEntities(chunk);
    }

    // 注释 / PI / DOCTYPE / CDATA
    if (text.startsWith('<!--', lt)) {
      const end = text.indexOf('-->', lt + 4);
      i = end < 0 ? n : end + 3;
      continue;
    }
    if (text.startsWith('<![CDATA[', lt)) {
      const end = text.indexOf(']]>', lt + 9);
      const content = end < 0 ? text.slice(lt + 9) : text.slice(lt + 9, end);
      stack[stack.length - 1].text += content;
      i = end < 0 ? n : end + 3;
      continue;
    }
    if (text.startsWith('<?', lt)) {
      const end = text.indexOf('?>', lt + 2);
      i = end < 0 ? n : end + 2;
      continue;
    }
    if (text.startsWith('<!', lt)) {
      const end = text.indexOf('>', lt + 2);
      i = end < 0 ? n : end + 1;
      continue;
    }

    // 找到标签结束的 '>'，引号内的 '>' 不算
    let j = lt + 1;
    let quote = null;
    for (; j < n; j++) {
      const c = text[j];
      if (quote) {
        if (c === quote) quote = null;
      } else if (c === '"' || c === "'") {
        quote = c;
      } else if (c === '>') {
        break;
      }
    }
    if (j >= n) break;

    let raw = text.slice(lt + 1, j).trim();
    i = j + 1;
    if (!raw) continue;

    if (raw[0] === '/') {
      const closeName = localName(raw.slice(1).trim());
      for (let k = stack.length - 1; k > 0; k--) {
        if (stack[k].name === closeName) {
          stack.length = k;
          break;
        }
      }
      continue;
    }

    let selfClose = false;
    if (raw.endsWith('/')) {
      selfClose = true;
      raw = raw.slice(0, -1).trimEnd();
    }
    const nameMatch = raw.match(/^[^\s/>]+/);
    if (!nameMatch) continue;
    const rawName = nameMatch[0];
    const name = localName(rawName);
    const attrText = raw.slice(nameMatch[0].length);
    const attrs = {};
    const attrRe = /([^\s=/>]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g;
    let am;
    while ((am = attrRe.exec(attrText)) !== null) {
      const key = localName(am[1]);
      attrs[key] = decodeEntities(am[2] !== undefined ? am[2] : am[3]);
    }

    const node = { name, attrs, children: [], text: '' };
    stack[stack.length - 1].children.push(node);
    if (!selfClose) stack.push(node);
  }

  const root = documentNode.children.find((c) => c.name === 'IPC-2581') || documentNode.children[0];
  if (!root) throw new Error('IPC-2581 文件解析失败：没有找到 XML 根元素');
  return root;
}

// ==================== 节点/数值辅助 ====================

function childrenOf(node, name) {
  if (!node) return [];
  return node.children.filter((c) => c.name === name);
}

function childOf(node, name) {
  if (!node) return null;
  for (const c of node.children) if (c.name === name) return c;
  return null;
}

function num(value, fallback = 0) {
  if (value === undefined || value === null || value === '') return fallback;
  const n = Number(value);
  return Number.isFinite(n) ? n : fallback;
}

function boolAttr(value) {
  return value === 'true' || value === '1' || value === 'TRUE';
}

function readPoint(node, xKey = 'x', yKey = 'y') {
  const x = num(node?.attrs?.[xKey], NaN);
  const y = num(node?.attrs?.[yKey], NaN);
  return Number.isFinite(x) && Number.isFinite(y) ? [x, y] : null;
}

function readXform(node) {
  const xf = childOf(node, 'Xform');
  if (!xf) return null;
  return {
    rotation: num(xf.attrs.rotation, 0),
    mirror: boolAttr(xf.attrs.mirror),
  };
}

/** 对点应用旋转/镜像（不包含平移） */
function xfPoint(x, y, xf) {
  if (!xf) return [x, y];
  let px = xf.mirror ? -x : x;
  let py = y;
  if (xf.rotation) {
    const rad = (xf.rotation * Math.PI) / 180;
    const c = Math.cos(rad);
    const s = Math.sin(rad);
    const nx = px * c - py * s;
    const ny = px * s + py * c;
    px = nx;
    py = ny;
  }
  return [px, py];
}

function shiftShape(shape, dx, dy) {
  if (!dx && !dy) return shape;
  if (shape.kind === 'circle') return { ...shape, cx: shape.cx + dx, cy: shape.cy + dy };
  return { ...shape, pts: shape.pts.map(([x, y]) => [x + dx, y + dy]) };
}

// ==================== 几何读取 ====================

function arcPoints(sx, sy, ex, ey, cx, cy, clockwise) {
  const r = Math.hypot(sx - cx, sy - cy);
  if (!(r > 1e-12)) return [[ex, ey]];
  const start = Math.atan2(sy - cy, sx - cx);
  const end = Math.atan2(ey - cy, ex - cx);
  let delta = end - start;
  if (clockwise) {
    while (delta > 0) delta -= Math.PI * 2;
  } else {
    while (delta < 0) delta += Math.PI * 2;
  }
  if (Math.abs(delta) < 1e-9) delta = clockwise ? -Math.PI * 2 : Math.PI * 2;
  const steps = Math.max(2, Math.min(96, Math.ceil(Math.abs(delta) / (Math.PI / 18))));
  const pts = [];
  for (let k = 1; k <= steps; k++) {
    const a = start + (delta * k) / steps;
    pts.push([cx + r * Math.cos(a), cy + r * Math.sin(a)]);
  }
  // 终点以给定坐标为准，避免浮点误差
  pts[pts.length - 1] = [ex, ey];
  return pts;
}

function dedupePoints(pts) {
  const out = [];
  for (const p of pts) {
    const last = out[out.length - 1];
    if (!last || Math.abs(last[0] - p[0]) > 1e-9 || Math.abs(last[1] - p[1]) > 1e-9) out.push(p);
  }
  return out;
}

/** 读取 Polygon / Polyline 中的路径点；同一容器出现多个 PolyBegin 时返回多条路径 */
function readPolyPaths(el) {
  const paths = [];
  let current = null;
  for (const c of el.children) {
    if (c.name === 'PolyBegin') {
      const p = readPoint(c);
      if (p) {
        current = [p];
        paths.push(current);
      }
    } else if (c.name === 'PolyStepSegment') {
      const p = readPoint(c);
      if (p && current) current.push(p);
    } else if (c.name === 'PolyStepCurve') {
      const p = readPoint(c);
      if (p && current) {
        const prev = current[current.length - 1];
        const cx = num(c.attrs.centerX, NaN);
        const cy = num(c.attrs.centerY, NaN);
        const clockwise = boolAttr(c.attrs.clockwise);
        if (Number.isFinite(cx) && Number.isFinite(cy)) {
          current.push(...arcPoints(prev[0], prev[1], p[0], p[1], cx, cy, clockwise));
        } else {
          current.push(p);
        }
      }
    }
  }
  return paths.map(dedupePoints).filter((pts) => pts.length > 0);
}

/** 读取 Line/Polyline/Arc 的线宽（LineDesc 子节点，缺省 0 表示极细线） */
function readLineWidth(el) {
  const desc = childOf(el, 'LineDesc');
  if (!desc) return 0;
  return Math.max(0, num(desc.attrs.lineWidth, 0));
}

function readLocation(el, fallbackX = 0, fallbackY = 0) {
  const loc = childOf(el, 'Location');
  return [
    num(loc?.attrs?.x, num(el?.attrs?.centerX, num(el?.attrs?.x, fallbackX))),
    num(loc?.attrs?.y, num(el?.attrs?.centerY, num(el?.attrs?.y, fallbackY))),
  ];
}

function rectPolygon(cx, cy, w, h, xf) {
  const pts = [];
  const corners = [
    [-w / 2, -h / 2],
    [w / 2, -h / 2],
    [w / 2, h / 2],
    [-w / 2, h / 2],
  ];
  for (const [x, y] of corners) {
    const [px, py] = xfPoint(x, y, xf);
    pts.push([cx + px, cy + py]);
  }
  return pts;
}

// ==================== 图元描述（相对坐标） ====================

/**
 * 解析字典里的形状元素（EntryStandard / EntryUser 中的 Circle / RectCenter / Polygon ...）
 * 返回相对形状原点的图元描述列表：{kind:'circle',cx,cy,r} 或 {kind:'poly',pts}。
 */
function parseShapeElement(el, ctx) {
  if (!el || !el.name) return [];
  const name = el.name;
  if (name === 'Circle') {
    const r0 = num(el.attrs.radius, NaN);
    const r = Number.isFinite(r0) ? r0 : num(el.attrs.diameter, 0) / 2;
    const [cx, cy] = readLocation(el, 0, 0);
    if (!(r > 0)) return [];
    return [{ kind: 'circle', cx, cy, r }];
  }
  if (name === 'RectCenter' || name === 'RectRound' || name === 'RectCorner' || name === 'RectCham' || name === 'Obround') {
    let w = num(el.attrs.width, 0);
    let h = num(el.attrs.height, 0);
    if (name === 'Obround') {
      const d = num(el.attrs.diameter, 0);
      if (!w && d) w = d;
      if (!h && d) h = d;
    }
    if (!(w > 0) || !(h > 0)) return [];
    const [cx, cy] = readLocation(el, 0, 0);
    const xf = readXform(el);
    return [{ kind: 'poly', pts: rectPolygon(cx, cy, w, h, xf) }];
  }
  if (name === 'Polygon') {
    const rings = readPolyPaths(el);
    return rings.map((pts) => ({ kind: 'poly', pts }));
  }
  if (name === 'Contour') {
    const out = [];
    for (const poly of childrenOf(el, 'Polygon')) {
      for (const pts of readPolyPaths(poly)) out.push({ kind: 'poly', pts });
    }
    return out;
  }
  if (name === 'UserSpecial') {
    return el.children.flatMap((c) => parseShapeElement(c, ctx));
  }
  if (name === 'Location' || name === 'FillDescRef' || name === 'LineDesc' || name === 'Xform') {
    return [];
  }
  if (el.children.length) {
    return el.children.flatMap((c) => parseShapeElement(c, ctx));
  }
  return [];
}

function buildShapeDictionaries(content, ctx) {
  const stdRoot = childOf(content, 'DictionaryStandard');
  for (const entry of childrenOf(stdRoot, 'EntryStandard')) {
    const id = entry.attrs.id;
    if (!id) continue;
    const shapeEl = entry.children.find((c) => !['Xform', 'Location'].includes(c.name)) || entry;
    ctx.stdPrims.set(id, parseShapeElement(shapeEl, ctx));
  }
  const userRoot = childOf(content, 'DictionaryUser');
  for (const entry of childrenOf(userRoot, 'EntryUser')) {
    const id = entry.attrs.id;
    if (!id) continue;
    ctx.userPrims.set(id, parseShapeElement(entry, ctx));
  }
}

// ==================== PadStack / Package ====================

function resolvePadShapes(padEl, ctx, layerRef) {
  const stdRef = childOf(padEl, 'StandardPrimitiveRef');
  if (stdRef && ctx.stdPrims.has(stdRef.attrs.id)) {
    return ctx.stdPrims.get(stdRef.attrs.id);
  }
  const userRef = childOf(padEl, 'UserPrimitiveRef');
  if (userRef && ctx.userPrims.has(userRef.attrs.id)) {
    return ctx.userPrims.get(userRef.attrs.id);
  }
  const psRef = padEl.attrs.padstackDefRef;
  if (!psRef) return [];
  const ps = ctx.padstacks.get(psRef);
  if (!ps) return [];
  let defs = ps.pads.filter((p) => p.padUse !== 'ANTIPAD' && p.padUse !== 'THERMAL' && (!layerRef || !p.layerRef || p.layerRef === layerRef));
  let regular = defs.filter((p) => p.padUse === 'REGULAR');
  if (regular.length) defs = regular;
  if (!defs.length) {
    defs = ps.pads.filter((p) => p.padUse === 'REGULAR');
  }
  const shapes = [];
  for (const def of defs) {
    for (const sh of def.shapes) shapes.push(shiftShape(sh, def.x, def.y));
  }
  return shapes;
}

function parsePadstackDefs(step, ctx) {
  for (const psd of childrenOf(step, 'PadStackDef')) {
    const name = psd.attrs.name;
    if (!name) continue;
    const record = { name, pads: [], hole: null };
    for (const c of psd.children) {
      if (c.name === 'PadstackPadDef') {
        const layerRef = c.attrs.layerRef || '';
        const padUse = (c.attrs.padUse || 'REGULAR').toUpperCase();
        const refNode = childOf(c, 'StandardPrimitiveRef') || childOf(c, 'UserPrimitiveRef');
        let shapes = [];
        if (refNode) {
          shapes = refNode.name === 'StandardPrimitiveRef'
            ? (ctx.stdPrims.get(refNode.attrs.id) || [])
            : (ctx.userPrims.get(refNode.attrs.id) || []);
        }
        const [x, y] = readLocation(c, 0, 0);
        record.pads.push({ layerRef, padUse, x, y, shapes });
      } else if (c.name === 'PadstackHoleDef') {
        const [x, y] = readLocation(c, num(c.attrs.x, 0), num(c.attrs.y, 0));
        record.hole = {
          x: num(c.attrs.x, x),
          y: num(c.attrs.y, y),
          diameter: num(c.attrs.diameter, 0),
          platingStatus: c.attrs.platingStatus || '',
        };
      }
    }
    ctx.padstacks.set(name, record);
  }
}

function parsePackages(step, ctx) {
  for (const pkg of childrenOf(step, 'Package')) {
    const name = pkg.attrs.name;
    if (!name) continue;
    const record = { name, outlines: [], pads: [] };

    const outlineNode = childOf(pkg, 'Outline');
    for (const poly of childrenOf(outlineNode, 'Polygon')) {
      for (const pts of readPolyPaths(poly)) record.outlines.push(pts);
    }

    // 优先用 LandPattern 的焊盘（带 PinRef），没有再用 Pin 定义兜底
    const landPattern = childOf(pkg, 'LandPattern');
    let padNodes = childrenOf(landPattern, 'Pad');
    let padIsPin = false;
    if (!padNodes.length) {
      padNodes = childrenOf(pkg, 'Pin');
      padIsPin = true;
    }
    for (const padNode of padNodes) {
      const [x, y] = readLocation(padNode, 0, 0);
      const shapes = resolvePadShapes(padNode, ctx, '');
      if (!shapes.length) continue;
      const pinRef = childOf(padNode, 'PinRef');
      const pin = padIsPin ? (padNode.attrs.number || '') : (pinRef?.attrs?.pin || '');
      const xform = readXform(padNode);
      record.pads.push({ x, y, pin, xform, shapes });
    }
    ctx.packages.set(name, record);
  }
}

// ==================== 主解析 ====================

/**
 * 解析 IPC-2581 XML 文本。
 *
 * @param {string} xmlText IPC-2581 文件内容
 * @returns {object} 归一化后的浏览模型
 */
export function parseIpc2581(xmlText) {
  const root = parseXmlLite(xmlText);
  if (root.name !== 'IPC-2581') {
    throw new Error('不是有效的 IPC-2581 文件：根元素应为 IPC-2581');
  }

  const content = childOf(root, 'Content');
  const ecad = childOf(root, 'Ecad');
  const cadHeader = childOf(ecad, 'CadHeader');
  const cadData = childOf(ecad, 'CadData');
  const step = childOf(cadData, 'Step') || (ecad ? ecad.children.find((c) => c.name === 'Step') : null);
  if (!step) throw new Error('IPC-2581 文件缺少 Step 设计数据，无法显示布板图');

  const rawUnit = String(cadHeader?.attrs?.units || childOf(content, 'DictionaryStandard')?.attrs?.units || 'MILLIMETER').toUpperCase();
  const unitToMm = UNIT_TO_MM[rawUnit] || 1;
  const unitLabel = rawUnit === 'INCH' ? 'inch' : rawUnit === 'MICRON' ? 'µm' : rawUnit === 'MIL' ? 'mil' : 'mm';

  const ctx = {
    stdPrims: new Map(),
    userPrims: new Map(),
    padstacks: new Map(),
    packages: new Map(),
  };

  buildShapeDictionaries(content, ctx);
  parsePadstackDefs(step, ctx);
  parsePackages(step, ctx);

  // ---------- 颜色 ----------
  const colorMap = new Map();
  const colorRoot = childOf(content, 'DictionaryColor');
  for (const entry of childrenOf(colorRoot, 'EntryColor')) {
    const id = entry.attrs.id;
    const color = childOf(entry, 'Color');
    if (!id || !color) continue;
    const r = Math.max(0, Math.min(255, Math.round(num(color.attrs.r, 0))));
    const g = Math.max(0, Math.min(255, Math.round(num(color.attrs.g, 0))));
    const b = Math.max(0, Math.min(255, Math.round(num(color.attrs.b, 0))));
    colorMap.set(id, `rgb(${r},${g},${b})`);
  }

  // ---------- 图层元数据与顺序 ----------
  const layerDefs = new Map();
  for (const layer of childrenOf(cadData, 'Layer')) {
    if (!layer.attrs.name) continue;
    layerDefs.set(layer.attrs.name, {
      name: layer.attrs.name,
      function: layer.attrs.layerFunction || '',
      side: layer.attrs.side || '',
    });
  }
  const layerOrder = [];
  for (const ref of childrenOf(content, 'LayerRef')) {
    if (ref.attrs.name && !layerOrder.includes(ref.attrs.name)) layerOrder.push(ref.attrs.name);
  }
  for (const name of layerDefs.keys()) {
    if (!layerOrder.includes(name)) layerOrder.push(name);
  }

  const layerMap = new Map();
  let innerColorIndex = 0;
  function colorForLayer(name, def) {
    const direct = colorMap.get(`COLOR_${name}`) || colorMap.get(`COLOR_${String(name).toUpperCase()}`);
    if (direct) return direct;
    const upper = String(name).toUpperCase();
    if (FALLBACK_LAYER_COLORS[upper]) return FALLBACK_LAYER_COLORS[upper];
    const fn = String(def?.function || '').toUpperCase();
    if (fn === 'DRILL') return FALLBACK_LAYER_COLORS.DRILL;
    if (fn === 'DIELPREG' || fn === 'DIELECTRIC') return '#c8cdd4';
    if (fn === 'SILKSCREEN' || fn === 'SILKSCREEN_TOP' || fn === 'SILKSCREEN_BOTTOM') return FALLBACK_LAYER_COLORS.SILKSCREEN_TOP;
    const color = INNER_COLORS[innerColorIndex % INNER_COLORS.length];
    innerColorIndex += 1;
    return color;
  }
  function ensureLayer(name) {
    if (!name) name = 'UNKNOWN';
    if (layerMap.has(name)) return layerMap.get(name);
    const def = layerDefs.get(name) || { name, function: '', side: '' };
    const layer = {
      name,
      function: def.function || '',
      side: def.side || '',
      color: colorForLayer(name, def),
      primitives: [],
      featureCount: 0,
    };
    layerMap.set(name, layer);
    if (!layerOrder.includes(name)) layerOrder.push(name);
    return layer;
  }

  // ---------- 逻辑网络（先解析，供器件焊盘挂 net） ----------
  const netMap = new Map();
  const pinNet = new Map();
  for (const ln of childrenOf(step, 'LogicalNet')) {
    const name = ln.attrs.name || '';
    if (!name) continue;
    let record = netMap.get(name);
    if (!record) {
      record = { name, pinCount: 0, pins: [] };
      netMap.set(name, record);
    }
    for (const pr of ln.children) {
      if (pr.name !== 'PinRef') continue;
      const comp = pr.attrs.componentRef || '';
      const pin = pr.attrs.pin || '';
      if (!comp || !pin) continue;
      record.pins.push({ componentRef: comp, pin });
      record.pinCount += 1;
      pinNet.set(`${comp}::${pin}`, name);
    }
  }

  const skipped = {};
  const noteSkipped = (tag) => { skipped[tag] = (skipped[tag] || 0) + 1; };

  // ---------- 板框 ----------
  const profile = [];
  const profileNode = childOf(step, 'Profile');
  if (profileNode) {
    for (const poly of childrenOf(profileNode, 'Polygon')) {
      for (const pts of readPolyPaths(poly)) if (pts.length >= 2) profile.push(pts);
    }
  }
  // 板框尺寸与整体包围盒分开：器件焊盘可能略微伸出板边，整体包围盒用于适配视图，
  // 底部显示的「板框尺寸」仍应取 Profile 的真实尺寸
  let pbMinX = Infinity, pbMinY = Infinity, pbMaxX = -Infinity, pbMaxY = -Infinity;
  for (const ring of profile) {
    for (const [x, y] of ring) {
      if (x < pbMinX) pbMinX = x;
      if (x > pbMaxX) pbMaxX = x;
      if (y < pbMinY) pbMinY = y;
      if (y > pbMaxY) pbMaxY = y;
    }
  }
  const hasProfileBounds = Number.isFinite(pbMinX) && Number.isFinite(pbMinY);

  // ---------- 器件与封装转换 ----------
  const components = [];
  const placedHoleCandidates = [];
  for (const compNode of childrenOf(step, 'Component')) {
    const refDes = compNode.attrs.refDes || '';
    if (!refDes) continue;
    const packageRef = compNode.attrs.packageRef || '';
    const part = compNode.attrs.part || '';
    const layerRef = compNode.attrs.layerRef || (compNode.attrs.mountSide === 'BOTTOM' ? 'BOTTOM' : 'TOP');
    const mountSide = compNode.attrs.mountSide || (layerRef === 'BOTTOM' ? 'BOTTOM' : 'TOP');
    const [x, y] = readLocation(compNode, 0, 0);
    const xf = readXform(compNode);
    const component = {
      refDes,
      part,
      packageRef,
      layerRef,
      mountSide,
      x,
      y,
      rotation: xf?.rotation || 0,
      mirror: !!xf?.mirror,
      outlines: [],
      bbox: null,
      pinCount: 0,
    };
    const pkg = ctx.packages.get(packageRef);
    const placeXf = { rotation: component.rotation, mirror: component.mirror };
    const layer = ensureLayer(layerRef || 'TOP');

    if (pkg) {
      // 封装外框
      for (const outline of pkg.outlines) {
        const world = outline.map(([px, py]) => {
          const [tx, ty] = xfPoint(px, py, placeXf);
          return [tx + x, ty + y];
        });
        component.outlines.push(world);
      }
      // 封装焊盘（LandPattern / Pin），挂到对应器件层
      for (const pad of pkg.pads) {
        const net = pad.pin ? (pinNet.get(`${refDes}::${pad.pin}`) || '') : '';
        for (const shape of pad.shapes) {
          if (shape.kind === 'circle') {
            const [cx, cy] = xfPoint(pad.x + shape.cx, pad.y + shape.cy, placeXf);
            layer.primitives.push({
              kind: 'circle', cx: cx + x, cy: cy + y, r: shape.r, net, comp: refDes,
            });
          } else {
            const pts = shape.pts.map(([px, py]) => {
              const [wx, wy] = xfPoint(pad.x + px, pad.y + py, placeXf);
              return [wx + x, wy + y];
            });
            layer.primitives.push({ kind: 'poly', pts, net, comp: refDes });
          }
        }
        if (pad.pin) component.pinCount += 1;
      }
    }

    // 计算 bbox（外框优先，没有就用中心小方块兜底）
    let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
    const consume = (px, py) => {
      if (px < minX) minX = px;
      if (px > maxX) maxX = px;
      if (py < minY) minY = py;
      if (py > maxY) maxY = py;
    };
    for (const ring of component.outlines) {
      for (const [px, py] of ring) consume(px, py);
    }
    if (!Number.isFinite(minX)) {
      consume(x - 0.001, y - 0.001);
      consume(x + 0.001, y + 0.001);
    }
    component.bbox = { minX, minY, maxX, maxY };
    components.push(component);
  }

  // ---------- 图层图元（LayerFeature） ----------
  function pushPrimitive(layer, prim) {
    layer.primitives.push(prim);
    layer.featureCount += 1;
  }

  function addShapeToLayer(layer, shape, offsetX, offsetY, xform, net, comp) {
    if (shape.kind === 'circle') {
      const [cx, cy] = xform ? xfPoint(shape.cx, shape.cy, xform) : [shape.cx, shape.cy];
      pushPrimitive(layer, {
        kind: 'circle', cx: cx + offsetX, cy: cy + offsetY, r: shape.r, net, comp,
      });
    } else {
      const pts = shape.pts.map(([px, py]) => {
        const [tx, ty] = xform ? xfPoint(px, py, xform) : [px, py];
        return [tx + offsetX, ty + offsetY];
      });
      pushPrimitive(layer, { kind: 'poly', pts, net, comp });
    }
  }

  function parseFeatureElement(el, layer, net, comp) {
    const name = el.name;
    switch (name) {
      case 'Polyline': {
        const paths = readPolyPaths(el);
        const width = readLineWidth(el);
        for (const pts of paths) {
          if (pts.length >= 2) pushPrimitive(layer, { kind: 'line', pts, width, net, comp });
        }
        return;
      }
      case 'Line': {
        const sx = num(el.attrs.startX, NaN), sy = num(el.attrs.startY, NaN);
        const ex = num(el.attrs.endX, NaN), ey = num(el.attrs.endY, NaN);
        if (!Number.isFinite(sx) || !Number.isFinite(sy) || !Number.isFinite(ex) || !Number.isFinite(ey)) {
          noteSkipped('Line(missing coords)');
          return;
        }
        pushPrimitive(layer, { kind: 'line', pts: [[sx, sy], [ex, ey]], width: readLineWidth(el), net, comp });
        return;
      }
      case 'Arc': {
        const sx = num(el.attrs.startX, NaN), sy = num(el.attrs.startY, NaN);
        const ex = num(el.attrs.endX, NaN), ey = num(el.attrs.endY, NaN);
        const cx = num(el.attrs.centerX, NaN), cy = num(el.attrs.centerY, NaN);
        if (![sx, sy, ex, ey, cx, cy].every(Number.isFinite)) {
          noteSkipped('Arc(missing coords)');
          return;
        }
        const pts = [[sx, sy], ...arcPoints(sx, sy, ex, ey, cx, cy, boolAttr(el.attrs.clockwise))];
        pushPrimitive(layer, { kind: 'line', pts: dedupePoints(pts), width: readLineWidth(el), net, comp });
        return;
      }
      case 'Polygon': {
        const rings = readPolyPaths(el);
        const width = readLineWidth(el);
        for (const pts of rings) {
          if (pts.length >= 3) pushPrimitive(layer, { kind: 'poly', pts, net, comp });
        }
        if (width > 0 && rings.length) {
          for (const pts of rings) {
            if (pts.length >= 2) pushPrimitive(layer, { kind: 'line', pts: [...pts, pts[0]], width, net, comp });
          }
        }
        return;
      }
      case 'Contour': {
        const rings = [];
        for (const poly of childrenOf(el, 'Polygon')) {
          for (const pts of readPolyPaths(poly)) if (pts.length >= 3) rings.push(pts);
        }
        // 一个 Contour 的首环是外轮廓，其余环按偶数填充处理成独立多边形（避免复杂绕向判断）
        for (const pts of rings) pushPrimitive(layer, { kind: 'poly', pts, net, comp });
        return;
      }
      case 'Circle': {
        const r0 = num(el.attrs.radius, NaN);
        const r = Number.isFinite(r0) ? r0 : num(el.attrs.diameter, 0) / 2;
        if (!(r > 0)) return;
        const [cx, cy] = readLocation(el, num(el.attrs.centerX, 0), num(el.attrs.centerY, 0));
        pushPrimitive(layer, { kind: 'circle', cx, cy, r, net, comp });
        return;
      }
      case 'RectCenter':
      case 'RectRound':
      case 'RectCorner':
      case 'RectCham':
      case 'Obround': {
        let w = num(el.attrs.width, 0);
        let h = num(el.attrs.height, 0);
        if (name === 'Obround') {
          const d = num(el.attrs.diameter, 0);
          if (!w && d) w = d;
          if (!h && d) h = d;
        }
        if (!(w > 0) || !(h > 0)) return;
        const [cx, cy] = readLocation(el, 0, 0);
        const xf = readXform(el);
        pushPrimitive(layer, { kind: 'poly', pts: rectPolygon(cx, cy, w, h, xf), net, comp });
        return;
      }
      case 'Pad': {
        const [px, py] = readLocation(el, 0, 0);
        const xf = readXform(el);
        const shapes = resolvePadShapes(el, ctx, layer.name);
        for (const shape of shapes) addShapeToLayer(layer, shape, px, py, xf, net, comp);
        const psRef = el.attrs.padstackDefRef;
        const ps = psRef ? ctx.padstacks.get(psRef) : null;
        if (ps?.hole && ps.hole.diameter > 0) {
          const [hx, hy] = xf ? xfPoint(ps.hole.x, ps.hole.y, xf) : [ps.hole.x, ps.hole.y];
          placedHoleCandidates.push({
            x: px + hx, y: py + hy, diameter: ps.hole.diameter, platingStatus: ps.hole.platingStatus, net, comp,
          });
        }
        return;
      }
      case 'Hole': {
        const diameter = num(el.attrs.diameter, 0);
        if (!(diameter > 0)) return;
        const [hx, hy] = readLocation(el, num(el.attrs.x, 0), num(el.attrs.y, 0));
        pushPrimitive(layer, {
          kind: 'circle', cx: hx, cy: hy, r: diameter / 2, net, comp, isHole: true,
        });
        return;
      }
      case 'Location':
      case 'LineDesc':
      case 'FillDescRef':
      case 'ColorRef':
      case 'NonstandardAttribute':
        return;
      default:
        noteSkipped(name);
    }
  }

  const drillLayerNames = new Set();
  for (const lf of childrenOf(step, 'LayerFeature')) {
    const layerRef = lf.attrs.layerRef || '';
    if (!layerRef) continue;
    const layer = ensureLayer(layerRef);
    const layerDef = layerDefs.get(layerRef);
    if (layerDef?.function === 'DRILL' || /DRILL/i.test(layerRef)) drillLayerNames.add(layerRef);

    for (const set of childrenOf(lf, 'Set')) {
      const net = set.attrs.net || '';
      const comp = set.attrs.componentRef || '';
      for (const item of set.children) {
        if (item.name === 'Features') {
          for (const f of item.children) parseFeatureElement(f, layer, net, comp);
        } else if (item.name === 'Pad' || item.name === 'Hole' || item.name === 'Polyline'
          || item.name === 'Polygon' || item.name === 'Line' || item.name === 'Arc'
          || item.name === 'Circle' || item.name === 'Contour') {
          parseFeatureElement(item, layer, net, comp);
        }
      }
    }
  }

  // 某些输出没有独立钻孔层，但 PadStackDef 里带孔 —— 此时把焊盘孔补到钻孔层
  let drillFeatureCount = 0;
  for (const name of drillLayerNames) drillFeatureCount += ensureLayer(name).primitives.length;
  if (drillFeatureCount === 0 && placedHoleCandidates.length) {
    const drillName = layerOrder.find((n) => /DRILL/i.test(n)) || 'DRILL';
    const drillLayer = ensureLayer(drillName);
    if (!drillLayerDefExists(layerDefs, drillName)) {
      drillLayer.function = drillLayer.function || 'DRILL';
      drillLayer.side = drillLayer.side || 'ALL';
      if (!colorMap.has(`COLOR_${drillName}`)) drillLayer.color = '#5b6470';
    }
    for (const h of placedHoleCandidates) {
      pushPrimitive(drillLayer, {
        kind: 'circle', cx: h.x, cy: h.y, r: h.diameter / 2, net: h.net, comp: h.comp, isHole: true,
      });
    }
  }

  // ---------- 收集网络（补上仅在图元里出现、LogicalNet 没列的） ----------
  const seenNetNames = new Set(netMap.keys());
  for (const layer of layerMap.values()) {
    for (const prim of layer.primitives) {
      if (prim.net && !seenNetNames.has(prim.net)) {
        seenNetNames.add(prim.net);
        netMap.set(prim.net, { name: prim.net, pinCount: 0, pins: [] });
      }
    }
  }
  const nets = Array.from(netMap.values());

  // ---------- 图层整理（只保留有图元的层；按可读顺序 TOP → 内层 → BOTTOM → DRILL） ----------
  const orderedLayers = layerOrder
    .map((name) => layerMap.get(name))
    .filter((layer) => layer && layer.primitives.length > 0);
  const sideRank = (layer) => {
    const fn = String(layer.function || '').toUpperCase();
    const name = String(layer.name || '').toUpperCase();
    if (fn === 'DRILL' || name.includes('DRILL')) return 40;
    if (fn === 'CONDUCTOR' && (layer.side === 'TOP' || name === 'TOP')) return 10;
    if (fn === 'CONDUCTOR' && (layer.side === 'BOTTOM' || name === 'BOTTOM')) return 30;
    if (fn === 'PLANE' || fn === 'CONDUCTOR' || fn === 'SIGNAL') return 20;
    return 35;
  };
  const parentRank = (layer) => {
    const fn = String(layer.function || '').toUpperCase();
    return fn === 'CONDUCTOR' || fn === 'PLANE' || fn === 'DRILL' || fn === 'SILKSCREEN' ? 0 : 1;
  };
  orderedLayers.sort((a, b) => {
    const r = parentRank(a) - parentRank(b);
    if (r !== 0) return r;
    return sideRank(a) - sideRank(b);
  });

  // ---------- 板框/全局包围盒 ----------
  let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
  const consumeBounds = (x, y) => {
    if (!Number.isFinite(x) || !Number.isFinite(y)) return;
    if (x < minX) minX = x;
    if (x > maxX) maxX = x;
    if (y < minY) minY = y;
    if (y > maxY) maxY = y;
  };
  for (const ring of profile) for (const [x, y] of ring) consumeBounds(x, y);
  for (const layer of orderedLayers) {
    for (const prim of layer.primitives) {
      if (prim.kind === 'circle') {
        consumeBounds(prim.cx - prim.r, prim.cy - prim.r);
        consumeBounds(prim.cx + prim.r, prim.cy + prim.r);
      } else {
        for (const [x, y] of prim.pts) consumeBounds(x, y);
      }
    }
  }
  for (const comp of components) {
    consumeBounds(comp.bbox.minX, comp.bbox.minY);
    consumeBounds(comp.bbox.maxX, comp.bbox.maxY);
  }
  if (!Number.isFinite(minX) || !Number.isFinite(minY)) {
    throw new Error('IPC-2581 文件里没有可显示的板框或图形几何');
  }
  // 当文件只有板框多边形时，profile 已经覆盖包围盒
  const bounds = {
    minX, minY, maxX, maxY,
    width: maxX - minX,
    height: maxY - minY,
    unitToMm,
    widthMm: (maxX - minX) * unitToMm,
    heightMm: (maxY - minY) * unitToMm,
  };
  const boardBounds = hasProfileBounds
    ? {
        minX: pbMinX, minY: pbMinY, maxX: pbMaxX, maxY: pbMaxY,
        width: pbMaxX - pbMinX, height: pbMaxY - pbMinY,
        unitToMm,
        widthMm: (pbMaxX - pbMinX) * unitToMm,
        heightMm: (pbMaxY - pbMinY) * unitToMm,
      }
    : bounds;

  const primitiveCount = orderedLayers.reduce((sum, l) => sum + l.primitives.length, 0);
  const drillPrimitives = orderedLayers
    .filter((l) => drillLayerNames.has(l.name) || /DRILL/i.test(l.name) || String(l.function).toUpperCase() === 'DRILL')
    .reduce((sum, l) => sum + l.primitives.length, 0);

  return {
    revision: root.attrs.revision || '',
    units: rawUnit,
    unitLabel,
    unitToMm,
    bounds,
    boardBounds,
    profile,
    layers: orderedLayers,
    components,
    nets,
    stats: {
      layerCount: orderedLayers.length,
      primitiveCount,
      componentCount: components.length,
      netCount: nets.length,
      drillCount: drillPrimitives,
      profilePointCount: profile.reduce((sum, ring) => sum + ring.length, 0),
      skipped,
    },
  };
}

function drillLayerDefExists(layerDefs, name) {
  return layerDefs.has(name);
}
