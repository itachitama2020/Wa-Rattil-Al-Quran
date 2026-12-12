/* Fit the visible printed artwork without changing the SVG or its aspect ratio. */
function bindPrintedArtwork(image, viewport) {
  if (image.hasAttribute('data-keep-margins')) {
    const observer = new ResizeObserver(() => positionVerseSelection(image));
    observer.observe(viewport);
    return () => observer.disconnect();
  }

  const sheet = image.parentElement;
  const fillHeight = image.hasAttribute("data-fill-height");
  let fitted = false;
  let observer;
  let active = true;
  image.decode().then(() => {
    if (!active) return;
    const canvas = document.createElement('canvas');
    const aspect = image.naturalWidth / image.naturalHeight;
    if (!Number.isFinite(aspect) || aspect <= 0) return;
    const resolution = 1100;
    canvas.width = Math.max(1, Math.round(resolution * Math.min(1, aspect)));
    canvas.height = Math.max(1, Math.round(resolution * Math.min(1, 1 / aspect)));
    const context = canvas.getContext('2d');
    if (!context) return;
    const {width, height} = canvas;
    context.drawImage(image, 0, 0, width, height);
    const pixels = context.getImageData(0, 0, width, height).data;
    let left = width, right = 0, top = height, bottom = 0;
    for (let y = 0; y < height; y++) {
      for (let x = 0; x < width; x++) {
        if (pixels[(y * width + x) * 4 + 3] === 0) continue;
        left = Math.min(left, x);
        right = Math.max(right, x + 1);
        top = Math.min(top, y);
        bottom = Math.max(bottom, y + 1);
      }
    }
    if (right <= left || bottom <= top) return;
    // Leave additional sample pixels around the antialiased boundary.
    left = Math.max(0, left - 2);
    top = Math.max(0, top - 2);
    right = Math.min(width, right + 2);
    bottom = Math.min(height, bottom + 2);
    const fit = () => {
      const availableWidth = viewport.clientWidth;
      const availableHeight = viewport.clientHeight;
      if (availableWidth <= 4 || availableHeight <= 4) return;
      const heightScale = (availableHeight - 4) / (bottom - top);
      const scale = fillHeight ? heightScale : Math.min((availableWidth - 4) / (right - left), heightScale);
      const sheetWidth = fillHeight ? Math.max(availableWidth, Math.ceil((right - left) * scale + 4)) : availableWidth;
      const previousWidth = sheet.offsetWidth;
      sheet.style.width = `${sheetWidth}px`;
      image.style.width = `${width * scale}px`;
      image.style.height = `${height * scale}px`;
      image.style.left = `${(sheetWidth - (left + right) * scale) / 2}px`;
      image.style.top = `${(availableHeight - (top + bottom) * scale) / 2}px`;
      image.dataset.fitted = 'ink';
      positionVerseSelection(image);
      if (fillHeight && (!fitted || sheetWidth !== previousWidth)) {
        viewport.scrollLeft = sheetWidth - availableWidth;
      }
      fitted = true;
    };
    fit();
    observer = new ResizeObserver(fit);
    observer.observe(viewport);
  }).catch(() => {
    // The original, contained page remains available if pixel sampling fails.
  });
  return () => { active = false; observer?.disconnect(); };
}

const printedPage = document.getElementById('printed-page');
if (printedPage) bindPrintedArtwork(printedPage, printedPage.closest('.artwork'));

// Extract only the edition's invisible ayah hit regions. The original image stays isolated.
const printedRegions = new WeakMap();
const originalArtwork = new WeakMap();
const svgNamespace = 'http://www.w3.org/2000/svg';

function verseRegions(image) {
  if (!image) return null;
  if (printedRegions.has(image)) return printedRegions.get(image);
  if (!image.complete || !image.naturalWidth) return null;
  const source = image.getAttribute('src');
  if (!source?.startsWith('data:image/svg+xml;base64,')) return null;
  let result = null;
  try {
    const text = new TextDecoder().decode(Uint8Array.from(atob(source.split(',')[1]), c => c.charCodeAt(0)));
    if (text.includes('data-word-verse=')) originalArtwork.set(image, {source, text});
    const svg = new DOMParser().parseFromString(text, 'image/svg+xml').documentElement;
    const box = svg.getAttribute('viewBox')?.trim().split(/[\s,]+/).map(Number);
    if (box?.length !== 4 || box.some(v => !Number.isFinite(v)) || box[2] <= 0 || box[3] <= 0) return null;
    const regions = [];
    for (const node of svg.querySelectorAll('.ayahPolygon')) {
      const key = node.getAttribute('surah') + ':' + node.getAttribute('ayah');
      const path = node.getAttribute('d');
      if (!/^\d{1,3}:\d{1,3}$/.test(key) || !path || !/^[MLZ\d.,+\s-]+$/.test(path)) continue;
      regions.push({key, path, shape:new Path2D(path)});
    }
    result = {box, regions, context:document.createElement('canvas').getContext('2d')};
  } catch {
    // The accessible verse list still works if a page has no usable hit regions.
  }
  printedRegions.set(image, result);
  return result;
}

function printedImageBounds(image, box) {
  const bounds = image.getBoundingClientRect();
  const scale = Math.min(bounds.width / box[2], bounds.height / box[3]);
  return {scale, x:bounds.left + (bounds.width - box[2] * scale) / 2,
    y:bounds.top + (bounds.height - box[3] * scale) / 2};
}

function printedVerseAt(image, x, y) {
  const data = verseRegions(image);
  if (!data?.context) return null;
  const {scale, x:left, y:top} = printedImageBounds(image, data.box);
  if (!(scale > 0)) return null;
  const px = data.box[0] + (x - left) / scale, py = data.box[1] + (y - top) / scale;
  return data.regions.find(region => data.context.isPointInPath(region.shape, px, py))?.key ?? null;
}

function highlightPrintedVerse(image, key) {
  if (!image) return;
  const sheet = image.parentElement;
  sheet.querySelector('.verse-selection')?.remove();
  if (!key) return;
  const data = verseRegions(image);
  const regions = data?.regions.filter(region => region.key === key);
  if (!regions?.length) return;
  const overlay = document.createElementNS(svgNamespace, 'svg');
  overlay.classList.add('verse-selection');
  overlay.setAttribute('viewBox', data.box.join(' '));
  overlay.setAttribute('aria-hidden', 'true');
  for (const region of regions) {
    const path = document.createElementNS(svgNamespace, 'path');
    path.setAttribute('d', region.path);
    path.setAttribute('fill', document.documentElement.dataset.metal==='silver'?'#899caa':'#ddb454');
    path.setAttribute('fill-opacity', '.40');
    overlay.append(path);
  }
  // Both printed editions have transparent paper. Paint the selection behind the ink.
  Object.assign(overlay.style, {position:'absolute',pointerEvents:'none'});
  sheet.insertBefore(overlay, image);
  positionVerseSelection(image);
}

function positionVerseSelection(image) {
  const sheet = image.parentElement;
  const overlay = sheet.querySelector('.verse-selection, .verse-masks');
  if (!overlay) return;
  const data = verseRegions(image);
  const {scale, x, y} = printedImageBounds(image, data.box);
  const host = sheet.getBoundingClientRect();
  Object.assign(overlay.style, {left:`${x - host.left}px`,top:`${y - host.top}px`,
    width:`${data.box[2] * scale}px`,height:`${data.box[3] * scale}px`});
}

function nativeVerseAt(x, y) {
  const viewport = window.visualViewport;
  if (!printedPage || !viewport) return null;
  return printedVerseAt(printedPage, x / viewport.scale + viewport.offsetLeft, y / viewport.scale + viewport.offsetTop);
}

if (printedPage?.dataset.verse) {
  printedPage.decode().then(() => highlightPrintedVerse(printedPage, printedPage.dataset.verse)).catch(() => {});
}

// Cover every subpath of an ayah together. Never inject page markup into the document.
function maskPrintedVerses(image, csv) {
  const sheet = image.parentElement;
  sheet.querySelector('.verse-masks')?.remove();
  sheet.querySelector('.verse-selection')?.remove();
  image.dataset.masks = csv;
  const data = verseRegions(image);
  const original = originalArtwork.get(image);
  if (!csv) {
    if (original) image.src = original.source;
    image.style.visibility = 'visible';
    return;
  }
  image.style.visibility = 'hidden';
  if (!data?.context) return;
  const keys = csv.split(',');
  if (original) {
    const hidden = new Set(keys);
    // Word groups keep their positions. Hide only the ink belonging to the selected ayahs.
    const text = original.text.replace(/<g data-word-verse="(\d{1,3}:\d{1,3})" /g,
      (tag, key) => hidden.has(key) ? tag + 'visibility="hidden" ' : tag);
    // Packed V4 uses ASCII paths, coordinates, and verse identifiers.
    image.src = 'data:image/svg+xml;base64,' + btoa(text);
  }
  const dark = image.hasAttribute('data-dark');
  const svg = document.createElementNS(svgNamespace,'svg');
  svg.classList.add('verse-masks');
  svg.setAttribute('viewBox',data.box.join(' '));
  svg.setAttribute('aria-hidden','true');
  Object.assign(svg.style,{position:'absolute',pointerEvents:'none',overflow:'visible'});
  const add = (parent,tag,props) => {
    const node = document.createElementNS(svgNamespace,tag);
    for (const [name,value] of Object.entries(props)) node.setAttribute(name,value);
    parent.append(node);
    return node;
  };
  for (const key of keys) {
    const regions = data.regions.filter(r=>r.key===key);
    if (!regions.length) return;
    const group = add(svg,'g',{'data-key':key});
    const even = data.regions.indexOf(regions[0]) % 2 === 0;
    const paper = dark ? (even?'#323d40':'#3f494a') : (even?'#f5ead3':'#ece4d3');
    if (!original) for (const r of regions) add(group,'path',{d:r.path,fill:paper,stroke:paper,'stroke-width':1.15});
    // Find a point inside a wide part, even on a stepped or disjoint verse.
    const r = regions[0];
    const coords = r.path.match(/-?[\d.]+/g).map(Number);
    const xs = coords.filter((_,i)=>i%2===0), ys = coords.filter((_,i)=>i%2);
    const x0 = Math.min(...xs), x1 = Math.max(...xs), y0 = Math.min(...ys), y1 = Math.max(...ys);
    let best = -1, cx, cy;
    for (let y=y0+4;y<y1;y+=3) {
      let left = null;
      for (let x=x0;x<x1+4;x+=3) {
        if (data.context.isPointInPath(r.shape,x,y)) { left ??= x; continue; }
        if (left===null) continue;
        const score = Math.min(45,(x-left)/2,y-y0,y1-y) - Math.abs(y-(y0+y1)/2)*.1;
        if (score>best) { best=score; cx=(x+left-3)/2; cy=y; }
        left = null;
      }
    }
    if (best<0) continue;
    const radius = Math.min(13,Math.max(6,best-2));
    add(group,'circle',{cx,cy,r:radius,fill:dark?'#283237':'#fffcf2',stroke:'#b99a5b','stroke-width':.9});
    const label = add(group,'text',{x:cx,y:cy+radius*.36,'font-size':radius*(key.split(':')[1].length>2?.85:1.01),'font-weight':'bold',
      'text-anchor':'middle',fill:dark?'#faebc5':'#53442b','font-family':'Tahoma,Arial,sans-serif'});
    label.textContent = key.split(':')[1].replace(/[0-9]/g,d=>'٠١٢٣٤٥٦٧٨٩'[d]);
  }
  const reveal = () => {
    if (image.dataset.masks !== csv) return;
    sheet.append(svg);
    positionVerseSelection(image);
    image.style.visibility = 'visible';
  };
  if (original) image.decode().then(reveal).catch(() => {});
  else reveal();
}

if (printedPage?.dataset.masks) {
  printedPage.decode().then(()=>maskPrintedVerses(printedPage,printedPage.dataset.masks)).catch(()=>{});
}
