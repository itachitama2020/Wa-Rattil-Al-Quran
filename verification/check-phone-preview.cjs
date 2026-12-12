const { chromium, devices } = require('playwright');
const { resolve } = require('node:path');
const { pathToFileURL } = require('node:url');
const assert = require('node:assert/strict');


async function geometry(img) {
  return img.evaluate(async image => {
    await image.decode();
    const box = image.getBoundingClientRect();
    const viewport = image.closest('.artwork').getBoundingClientRect();
    const canvas = document.createElement('canvas');
    canvas.width = Math.ceil(box.width);
    canvas.height = Math.ceil(box.height);
    const context = canvas.getContext('2d');
    context.drawImage(image, 0, 0, box.width, box.height);
    const data = context.getImageData(0, 0, canvas.width, canvas.height).data;
    let l = canvas.width, t = canvas.height, r = 0, b = 0;
    for (let y = 0; y < canvas.height; y++) {
      for (let x = 0; x < canvas.width; x++) {
        if (data[(y * canvas.width + x) * 4 + 3] === 0) continue;
        l = Math.min(l, x); t = Math.min(t, y); r = Math.max(r, x+1); b = Math.max(b, y+1);
      }
    }
    return {ink: {left: box.left+l, right: box.left+r, top: box.top+t, bottom: box.top+b,
      width:r-l, height:b-t}, viewport:viewport.toJSON(), width:box.width, height:box.height,
      aspect:image.naturalWidth/image.naturalHeight};
  });
}

async function assertCompleteArtwork(image) {
  const bounds = await geometry(image);
  assert.ok(bounds.ink.width > 0 && bounds.ink.height > 0);
  assert.ok(bounds.ink.left >= bounds.viewport.left && bounds.ink.right <= bounds.viewport.right);
  assert.ok(bounds.ink.top >= bounds.viewport.top && bounds.ink.bottom <= bounds.viewport.bottom);
  if (await image.getAttribute('data-fitted') === 'ink') {
    assert.ok(Math.abs(bounds.width / bounds.height - bounds.aspect) < .002);
    const horizontalFill = bounds.ink.width / bounds.viewport.width;
    const verticalFill = bounds.ink.height / bounds.viewport.height;
    assert.ok(Math.max(horizontalFill, verticalFill) >= .96);
  }
  return bounds;
}


async function selectOption(page,name) {
  const target=page.getByRole('button',{name,exact:true});
  if (await target.count()===0) await page.getByRole('dialog').waitFor();
  if (await target.count()===0 && await page.getByRole('tab',{name:'العرض',exact:true}).count()) {
    const tab=name==='قارئ التلاوة'?'التلاوة':
      ['فهرس السور','تغيير الفاصل','حفظ علامة','إلى صفحة','الانتقال إلى العلامة'].includes(name)?'المزيد':'العرض';
    await page.getByRole('tab',{name:tab,exact:true}).click();
  }
  await target.click();
}

async function checkMobile(browser, url) {
  const context = await browser.newContext({ ...devices['Pixel 5'], viewport: {width:360,height:760} });
  try {
    const page = await context.newPage();
    const client = await context.newCDPSession(page);
    await page.goto(url);
    await page.waitForSelector('img[data-fitted=ink]');
    await page.locator('figure').tap();
    await page.getByRole('button',{name:'تكبير لملء الارتفاع'}).tap();
    await page.waitForSelector('img[data-fitted=ink]');
    const start = await page.locator('.artwork').evaluate(el => el.scrollLeft);
    assert.ok(start > 20);
    await touchDrag(client);
    await page.waitForFunction(left => document.querySelector('.artwork').scrollLeft < left, start);
    assert.match(await page.locator('figure').getAttribute('aria-label'),/٤٢$/);
    await page.locator('figure').tap();
    await page.getByRole('button',{name:'عرض الصفحة كاملة'}).tap();
    assert.equal(await page.locator('figure').getAttribute('data-fit'),null);

    if (process.argv.includes('--android-html')) {
      const native = await context.newPage();
      const nativeClient = await context.newCDPSession(native);
      const consoleErrors = [];
      native.on('console', message => {
        if (message.type()==='error') consoleErrors.push(message.text());
      });
      await native.goto(pathToFileURL(resolve('build-check/reader-webview.html')).href);
      await native.waitForSelector('#printed-page[data-fitted=ink]');
      const initial = await native.locator('.artwork').evaluate(el => ({
        left:el.scrollLeft, max:el.scrollWidth-el.clientWidth, top:el.scrollTop
      }));
      assert.equal(initial.top,0);
      assert.ok(initial.left > 25 && Math.abs(initial.left-initial.max) < 2);
      await touchDrag(nativeClient);
      await native.waitForFunction(left => document.querySelector(".artwork").scrollLeft < left, initial.left);
      assert.deepEqual(consoleErrors,[]);
      console.log('Android HTML in Chromium: script hash policy, right-edge start and horizontal touch pan.');
    }
  } finally {
    await context.close();
  }
}

async function touchDrag(client) {
  const point = x => ({x,y:350,radiusX:8,radiusY:8,id:0});
  await client.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[point(96)]});
  for (const x of [122,146,177,210,242]) {
    await client.send('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:[point(x)]});
  }
  await client.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});
}

async function checkGesturesAndPlaces(browser, url) {
  const page = await browser.newPage({viewport:{width:420,height:900}});
  try {
    await page.goto(url);
    const frame = page.locator('figure');
    const image = page.locator('figure img');
    const choose = name => selectOption(page,name);
    await page.waitForSelector('img[data-fitted="ink"]');
    const original = await image.getAttribute('src');
    await frame.dblclick({delay:20});
    assert.equal(await frame.getAttribute('data-borderless'),'true');
    assert.equal(await image.getAttribute('src'),original);
    await page.waitForSelector('img[data-fitted="ink"]');
    await page.screenshot({path:'verification/phone-borderless.png'});
    assert.equal(await page.getByRole('dialog').count(),0);
    const target = await image.evaluate(img => {
      const data = verseRegions(img);
      const imagePosition = printedImageBounds(img,data.box);
      return {x:imagePosition.x + 180 * imagePosition.scale, y:imagePosition.y + 80 * imagePosition.scale};
    });
    await page.mouse.move(target.x,target.y);
    await page.mouse.down();
    await page.getByRole('heading',{name:'البقرة · الآية 253',exact:true}).waitFor();
    await page.mouse.up();
    const wheel=page.getByRole('dialog');
    assert.equal(await wheel.locator('.choices button').count(),7);
    const centre=await wheel.getByRole('button',{name:'إلغاء'}).boundingBox();
    const ribbon=await wheel.getByRole('button',{name:'تغيير الفاصل'}).boundingBox();
    const triangle=await wheel.getByRole('button',{name:'تشغيل الآية · ياسر سلامة'}).boundingBox();
    assert.ok(Math.abs(centre.x-ribbon.x)<1 && Math.abs(centre.y-ribbon.y-54)<1);
    assert.ok(triangle.x>centre.x && triangle.y<centre.y);
    const highlighted = await page.locator('.verse-selection path').getAttribute('d');
    assert.equal((highlighted.match(/M/g)||[]).length,2);
    await page.screenshot({path:'verification/phone-verse-options.png'});
    await choose('تغيير الفاصل');
    await page.getByRole('button',{name:/فاصل جديد/}).click();
    await frame.click();
    await choose('شريط الصفحات');
    const slider = page.getByRole('slider');
    await slider.fill(await slider.getAttribute('max'));
    assert.match(await page.locator('dialog output').textContent(),/٦٠٤/);
    assert.match(await slider.getAttribute('aria-valuetext'),/٦٠٤/);
    await page.screenshot({path:'verification/phone-page-slider.png'});
    await choose('حفظ موضع الشريط');
    await page.getByRole('button',{name:/فاصل جديد/}).click();
    await frame.click();
    await choose('تغيير الفاصل');
    await page.getByRole('button',{name:/الصفحة ٦٠٤ · المدينة/}).click();
    assert.match(await frame.getAttribute('aria-label'),/٦٠٤$/);
    await frame.click();
    await choose('تغيير الفاصل');
    await page.screenshot({path:'verification/phone-bookmark-dialog.png'});
    assert.ok(await page.getByRole('dialog').evaluate(el=>el.getBoundingClientRect().height<innerHeight*.5));
    await page.getByRole('button',{name:/البقرة · الآية 253 · المدينة/}).click();
    assert.match(await frame.getAttribute('aria-label'),/٤٢$/);
    assert.equal(await page.locator('.verse-selection path').getAttribute('d'),highlighted);
    await frame.dblclick({delay:20});
    assert.equal(await frame.getAttribute('data-borderless'),'false');
    assert.equal(await page.locator('.verse-selection path').getAttribute('d'),highlighted);
    assert.equal(await page.getByRole('dialog').count(),0);
    await frame.click();
    await choose('القرآن نصّي');
    const line=page.locator('[data-text-key="2:254"]');
    await line.scrollIntoViewIfNeeded();
    const point=await line.evaluate(el=>{
      const rect=el.getClientRects()[0];
      return {x:rect.x+rect.width/2,y:rect.y+rect.height/2};
    });
    await page.mouse.move(point.x,point.y);
    await page.mouse.down();
    await page.getByRole('dialog',{name:'البقرة · الآية 254'}).waitFor();
    await page.mouse.up();
    assert.equal(await line.getAttribute('class'),'text-selection');
    await choose('إلغاء');
    await frame.click();
    await choose('شريط الصفحات');
    await choose('حفظ موضع الشريط');
    await choose('فاصل جديد');
    await page.reload();
    await frame.click();
    await choose('الانتقال إلى العلامة');
    assert.equal(await line.getAttribute('class'),'text-selection');
    await frame.click();
    await choose('القرآن مصوّر');
    await page.waitForSelector('.verse-selection path');
    assert.notEqual(await page.locator('.verse-selection path').getAttribute('d'),highlighted);
    await page.setViewportSize({width:320,height:568});
    await page.evaluate(()=>{document.documentElement.style.fontSize='200%';});
    await frame.focus();
    await page.keyboard.press('ContextMenu');
    await choose('البقرة · الآية 253');
    const heading = page.getByRole('heading',{name:'البقرة · الآية 253',exact:true});
    assert.ok(await heading.evaluate(el=>{
      const box=el.getBoundingClientRect(),drawer=el.closest('dialog').getBoundingClientRect();
      return box.top>=drawer.top && box.bottom<=drawer.bottom && el.scrollHeight<=el.clientHeight;
    }));
    const overflowing = await page.locator('dialog button').evaluateAll(buttons => buttons
      .filter(el=>el.scrollWidth>el.clientWidth||el.scrollHeight>el.clientHeight)
      .map(el=>[el.textContent,el.scrollWidth,el.clientWidth,el.scrollHeight,el.clientHeight]));
    assert.deepEqual(overflowing,[]);
    const close = page.getByRole('button',{name:'إلغاء',exact:true});
    await close.scrollIntoViewIfNeeded();
    assert.ok(await close.evaluate(button=>button.getBoundingClientRect().bottom<=innerHeight));
    const play = page.getByRole('button',{name:'تشغيل الآية · ياسر سلامة',exact:true});
    await play.scrollIntoViewIfNeeded();
    assert.ok(await play.evaluate(el=>{
      const item=el.getBoundingClientRect(), area=el.parentElement.getBoundingClientRect();
      return item.top>=area.top-1 && item.bottom<=area.bottom+1;
    }));
    await page.screenshot({path:'verification/phone-verse-small.png'});
    await close.click();
    console.log('Reader gestures: rapid double tap, ayah polygon and highlight, bookmark slider save and reopen.');
  } finally {
    await page.close();
  }
}

async function checkFinishes(browser,url) {
  const page = await browser.newPage({viewport:{width:420,height:900}});
  try {
    await page.goto(url);
    const frame=page.locator('figure');
    const html=page.locator('html');
    const color=()=>frame.evaluate(el=>getComputedStyle(el).backgroundColor);
    const go=async name=>page.getByRole('button',{name,exact:true}).click();
    const shades=()=>page.locator('dialog .reader-tabs button[aria-selected=true]').evaluate(el=>getComputedStyle(el).backgroundImage);
    const originalColor=await color();
    await frame.click();
    await go('ثيمات اللمعان');
    await go('لمعان زجاجي');
    assert.equal(await html.getAttribute('data-finish'),'glass');
    const samples=await page.locator('dialog .theme-metal, dialog .theme-glass').evaluateAll(elements=>elements.map(el=>getComputedStyle(el).backgroundImage));
    assert.match(samples[0],/193, 152, 82/);
    assert.match(samples[1],/245, 226, 185/);
    await page.screenshot({path:'verification/phone-themes.png'});
    await go('إلغاء');
    await page.waitForSelector('img[data-fitted=ink]');
    await page.screenshot({path:'verification/phone-glass-reader.png'});
    await frame.click();
    await page.getByRole('dialog').waitFor();
    const glass = await shades();
    assert.match(glass,/245, 226, 185/);
    await page.screenshot({path:'verification/phone-glass-bubble.png'});
    await go('ثيمات اللمعان');
    await go('عكس ألوان الثيم');
    assert.match(await page.locator('.theme-status').textContent(),/فضي/);
    assert.equal(await html.getAttribute('data-finish'),'glass');
    assert.equal(await html.getAttribute('data-metal'),'silver');
    await go('إلغاء');
    await frame.click();
    await page.getByRole('dialog').waitFor();
    const reversedGlass = await shades();
    assert.match(reversedGlass,/217, 225, 226/);
    assert.equal(await color(),originalColor);
    await page.screenshot({path:'verification/phone-glass-silver.png'});
    await page.reload();
    assert.equal(await html.getAttribute('data-finish'),'glass');
    assert.equal(await html.getAttribute('data-metal'),'silver');
    console.log('Metal and glass settings: independent paper, alternating gold and silver, inversion and persistence.');
  } finally {
    await page.close();
  }
}

async function mockVerseStream(page) {
  // Generate a short silent response at test time, never package recitation assets.
  const wav = Buffer.alloc(44+16000,128);
  wav.write('RIFF'); wav.writeUInt32LE(wav.length-8,4); wav.write('WAVEfmt ',8);
  wav.writeUInt32LE(16,16); wav.writeUInt16LE(1,20); wav.writeUInt16LE(1,22);
  wav.writeUInt32LE(8000,24); wav.writeUInt32LE(8000,28); wav.writeUInt16LE(1,32);
  wav.writeUInt16LE(8,34); wav.write('data',36); wav.writeUInt32LE(wav.length-44,40);
  await page.route('https://everyayah.com/data/Yaser_Salamah_128kbps/*.mp3',
    route=>route.fulfill({status:200,contentType:'audio/wav',body:wav}));
}

async function checkStreamedRecitation(browser, url) {
  const page = await browser.newPage({viewport:{width:420, height:900}});
  const click = name => page.getByRole('button',{name,exact:true}).click();
  try {
    const opening = new URL(url);
    opening.searchParams.set('page','1');
    await page.goto(opening.href);
    await mockVerseStream(page);
    await page.locator('figure').click();
    await page.getByRole('tab',{name:'التلاوة'}).click();
    await click('تشغيل');
    await page.waitForFunction(()=>previewPlayer?.currentTime>0.05 && selection==='1:1');
    await click('إيقاف مؤقت');
    assert.ok(await page.evaluate(()=>previewPlayer.paused));
    await click('استئناف التلاوة');
    await click('الآية التالية');
    await page.waitForFunction(()=>selection==='1:2' && previewPlayer?.currentTime>0);
    await page.screenshot({path:'verification/phone-playback.png'});
    await click('الآية السابقة');
    await page.waitForFunction(()=>selection==='1:1' && previewPlayer?.currentTime>0);
    await page.waitForFunction(()=>selection==='1:2',null,{timeout:10000});
    await click('إيقاف التلاوة');
    assert.equal(await page.locator('.recitation-bar').count(),0);
    await page.locator('figure').press('ContextMenu');
    await click('الفاتحة · الآية 3');
    await click('تشغيل الآية · ياسر سلامة');
    await page.waitForFunction(()=>previewPlayer?.currentTime>0.05 && selection==='1:3');
    await page.waitForFunction(()=>!previewPlayer,null,{timeout:10000});
    assert.equal(await page.evaluate(()=>selection),'1:3');
    console.log('Test stream: pause, resume, next, previous, auto-advance and single verse stop.');
  } finally {
    await page.close();
  }
}

async function checkReview(browser,url) {
  const view=await browser.newPage({viewport:{width:420,height:900}});
  view.setDefaultTimeout(6500);
  const click=name=>view.getByRole('button',{name,exact:true}).click();
  const frame=view.locator('figure');
  const select=async name=>{await frame.press('ContextMenu');await click(name);};
  const snap=name=>view.screenshot({path:'verification/phone-'+name+'.png'});
  const masked=()=>view.locator('.verse-masks g').evaluateAll(nodes=>nodes.map(n=>n.dataset.key));
  const reveal=async key=>{
    const pos=await view.locator('[data-key="'+key+'"] circle').boundingBox();
    await view.mouse.click(pos.x+pos.width/2,pos.y+pos.height/2);
  };
  try {
    await view.goto(url);
    await view.waitForSelector('img[data-fitted=ink]');
    await select('البقرة · الآية 253');
    await click('اختبار الحفظ');
    await view.waitForSelector('.verse-masks');
    assert.deepEqual(await masked(),['2:253','2:254','2:255','2:256']);
    await snap('review');
    await reveal('2:255');
    assert.deepEqual(await masked(),['2:253','2:254','2:256']);
    await snap('review-reveal');
    await reveal('2:253');
    assert.deepEqual(await masked(),['2:254','2:256']);
    await click('إخفاء الكل');
    await view.waitForSelector('.verse-masks');
    assert.equal((await masked()).length,4);
    await click('إنهاء');
    assert.equal((await masked()).length,0);
    await view.goto(url.replace('page=42','page=1'));
    await select('الفاتحة · الآية 7');
    await click('بدء التحديد');
    await frame.press('ArrowRight');
    await select('البقرة · الآية 2');
    await snap('range');
    await click('إخفاء الآيات للمراجعة');
    await view.waitForSelector('.verse-masks');
    assert.deepEqual(await masked(),['1:7']);
    await reveal('1:7');
    await frame.press('ArrowRight');
    await view.waitForSelector('.verse-masks');
    assert.deepEqual(await masked(),['2:1','2:2']);
    await reveal('2:1');
    await frame.press('ArrowLeft');
    await view.waitForFunction(()=>document.querySelector('figure img').style.visibility==='visible');
    assert.equal((await masked()).length,0);
    await click('إنهاء');
    await mockVerseStream(view);
    await select('الفاتحة · الآية 7');await click('بدء التحديد');
    await frame.press('ArrowRight');await select('البقرة · الآية 1');
    await click('تشغيل التحديد · ياسر سلامة');
    await view.waitForFunction(()=>selection==='1:7'&&previewPlayer?.currentTime>0);
    await click('الآية التالية');
    await view.waitForFunction(()=>selection==='2:1'&&page===2&&previewPlayer?.currentTime>0);
    assert.ok(await view.getByRole('button',{name:'الآية التالية'}).isDisabled());
    await click('الآية السابقة');
    await view.waitForFunction(()=>selection==='1:7'&&page===1&&previewPlayer?.currentTime>0);
    await click('إيقاف التلاوة');
    await view.goto(url.replace('hafs','warsh').replace('page=42','page=604'));
    await view.evaluate(()=>{night=true;reviewPage()});
    await view.waitForSelector('.verse-masks');
    await view.setViewportSize({width:320,height:650});
    await view.evaluate(()=>document.documentElement.style.fontSize='200%');
    await view.waitForSelector('img[data-fitted=ink]');
    await snap('review-night');
    await reveal('114:1');
    assert.equal((await masked()).length,14);
    if(process.argv.includes('--android-html')){
      await view.goto(pathToFileURL(resolve('build-check/review-webview.html')).href);
      await view.waitForSelector('.verse-masks');
      assert.equal((await masked()).length,4);
      await view.evaluate(()=>maskPrintedVerses(printedPage,'2:253,2:254,2:256'));
      assert.equal((await masked()).length,3);
    }
    console.log('Review passed: multi-line reveal, inclusive cross-page range, streamed queue, Warsh, resize.');
  } finally { await view.close(); }
}

async function main() {
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PREVIEW_BROWSER });
  try {
    const page = await browser.newPage({ viewport: { width: 420, height: 900 } });
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const url = pathToFileURL(resolve('verification/phone-preview.html')).href+'?edition=hafs&page=42';
    await checkReview(browser,url);
    await page.goto(url);
    const image = page.getByRole('img');
    const frame = page.locator('figure');
    const open = async () => { await frame.click(); await page.getByRole('dialog').waitFor(); };
    const select = name => selectOption(page,name);
    const paper = () => frame.evaluate(el => getComputedStyle(el).backgroundColor);
    const swipe = async direction => {
      const rect = await frame.boundingBox();
      const x = rect.x + rect.width * (direction > 0 ? .2 : .8);
      const y = rect.y + rect.height / 2;
      await page.mouse.move(x, y);
      await page.mouse.down();
      await page.mouse.move(x + rect.width * .6 * direction, y, {steps:6});
      await page.mouse.up();
    };
    await image.evaluate(img => img.decode());
    await page.waitForSelector('img[data-fitted="ink"]');
    const full = await assertCompleteArtwork(image);
    assert.equal(await page.locator('.phone button').count(), 0);
    const initial = await image.getAttribute('src');
    const initialPaper = await paper();
    await page.screenshot({ path: 'verification/phone-reader.png' });
    await open();
    assert.equal(await page.getByRole('dialog').getAttribute('data-layout'), 'reader');
    assert.equal(await page.getByRole('tab',{name:'العرض'}).getAttribute('aria-selected'),'true');
    const proportions = await page.getByRole('dialog').evaluate(drawer => ({
      height:drawer.getBoundingClientRect().height,
      phone:document.querySelector('.phone').getBoundingClientRect().height
    }));
    assert.ok(proportions.height <= proportions.phone * .53);
    for (const [tab,option,shot,ratio] of [
      ['التلاوة','قارئ التلاوة','phone-reading-audio',.47],
      ['المزيد','فهرس السور','phone-reading-more',.60],
      ['العرض','لون الورق',null,.52]
    ]) {
      await page.getByRole('tab',{name:tab,exact:true}).click();
      assert.ok(await page.getByRole('button',{name:option,exact:true}).isVisible());
      const drawer=await page.getByRole('dialog').boundingBox();
      const screen=await page.locator('.app').boundingBox();
      assert.ok(Math.abs(drawer.height-screen.height*ratio)<1 && Math.abs(drawer.width-screen.width)<1);
      assert.ok(Math.abs(drawer.y+drawer.height-screen.y-screen.height)<1);
      if(shot) await page.screenshot({path:'verification/'+shot+'.png'});
    }
    const metalSurface=()=>page.getByRole('tab',{name:'العرض'}).evaluate(el=>getComputedStyle(el).backgroundImage);
    const goldPrimary=await metalSurface();
    assert.match(goldPrimary,/193, 152, 82/);
    const visibleRows=await page.locator('dialog .sheet-row').count();
    assert.ok(visibleRows>=4);
    assert.equal(await page.locator('.edition-strip img').count(),await page.evaluate(()=>Object.keys(editions).length));
    assert.equal(await page.locator('.swatches button[aria-pressed=true]').count(),1);
    const dialogTypography = await page.locator('dialog .choices .sheet-action').first().evaluate(element => {
      const style = getComputedStyle(element);
      const drawer = element.closest('dialog').getBoundingClientRect();
      const phone = document.querySelector('.phone').getBoundingClientRect();
      return {weight:Number(style.fontWeight),shadow:style.textShadow,inFrame:drawer.bottom < phone.bottom
        && drawer.top >= phone.top && drawer.left >= phone.left && drawer.right <= phone.right};
    });
    assert.ok(dialogTypography.weight >= 700 && dialogTypography.shadow !== 'none' && dialogTypography.inFrame);
    await page.screenshot({ path: 'verification/phone-bubble.png' });
    await select('انقسام الشاشة');
    assert.equal(await frame.getAttribute('data-preview-mode'),'split');
    assert.ok(await frame.locator('.artwork').isVisible());
    assert.ok(await frame.locator('.preview-verse-text').isVisible());
    await open();
    await select('القرآن نصّي');
    assert.equal(await frame.getAttribute('data-preview-mode'),'text');
    assert.ok(await frame.locator('.artwork').isHidden());
    assert.equal(await frame.locator('.preview-verse-text').count(),1);
    await open();
    assert.ok(await page.getByRole('button',{name:'تكبير لملء الارتفاع'}).isDisabled());
    await select('القرآن مصوّر');
    assert.equal(await frame.getAttribute('data-preview-mode'),null);
    await open();
    await page.getByRole('tab',{name:'التلاوة',exact:true}).click();
    await select('فاصل زمني');
    await select('٢ ث');
    assert.equal(await page.getByRole('button',{name:'فاصل زمني',exact:true}).getAttribute('aria-description'),'٢ ث');
    await page.getByRole('tab',{name:'العرض',exact:true}).click();
    await select('تكبير لملء الارتفاع');
    await page.waitForSelector('figure[data-fit="height"] img[data-fitted="ink"]');
    assert.equal(await image.getAttribute('src'), initial);
    const expanded = await geometry(image);
    assert.ok(expanded.ink.height / expanded.viewport.height >= .96);
    assert.ok(expanded.ink.height > full.ink.height * 1.15);
    const artwork = page.locator('.artwork');
    const initialScroll = await artwork.evaluate(el => el.scrollLeft);
    assert.ok(initialScroll > 20);
    await page.screenshot({ path: 'verification/phone-reader-zoom.png' });
    await swipe(1);
    assert.ok(await artwork.evaluate(el => el.scrollLeft) < initialScroll);
    assert.match(await frame.getAttribute('aria-label'), /٤٢$/);
    await open();
    await select('عرض الصفحة كاملة');
    await page.waitForSelector('img[data-fitted="ink"]');
    await assertCompleteArtwork(image);
    await open();
    await select('ثيمات اللمعان');
    await select('عكس ألوان الثيم');
    await select('إلغاء');
    assert.equal(await page.locator('html').getAttribute('data-metal'), 'silver');
    assert.equal(await image.getAttribute('src'), initial);
    assert.equal(await paper(), initialPaper);
    await page.waitForSelector('img[data-fitted="ink"]');
    await page.screenshot({ path: 'verification/phone-reader-silver.png' });
    await open();
    const silverPrimary=await metalSurface();
    assert.match(silverPrimary,/155, 162, 161/);
    assert.notEqual(silverPrimary,goldPrimary);
    await page.screenshot({ path: 'verification/phone-bubble-silver.png' });
    await page.reload();
    assert.equal(await page.locator('html').getAttribute('data-metal'), 'silver');
    await open();
    await select('أخضر هادئ');
    assert.equal(await paper(), 'rgb(228, 239, 216)');
    assert.equal(await image.getAttribute('src'), initial);
    await open();
    await select('المدينة · ورش');
    await image.evaluate(img => img.decode());
    assert.notEqual(await image.getAttribute('src'), initial);
    assert.equal(await image.getAttribute('data-keep-margins'), '');
    await assertCompleteArtwork(image);
    await page.screenshot({ path: 'verification/phone-warsh-opening.png' });
    await swipe(1);
    assert.match(await frame.getAttribute('aria-label'), /٢$/);
    assert.equal(await page.getByRole('dialog').count(), 0);
    await swipe(-1);
    assert.match(await frame.getAttribute('aria-label'), /١$/);
    await open();
    await select('حفظ علامة');
    assert.match(await page.locator('.reader-markers').textContent(), /علامة/);
    await open();
    await select('فهرس السور');
    const homeTab = name => page.getByRole('tab',{name,exact:true});
    assert.equal(await homeTab('السور').getAttribute('aria-selected'),'true');
    const filter = page.getByRole('searchbox');
    await filter.fill('٢');
    assert.equal(await page.locator('.index-link').count(),1);
    assert.match(await page.locator('.index-link').textContent(),/البقرة/);
    await filter.fill('الفاتحة');
    assert.equal(await page.locator('.index-link').count(),1);
    await filter.fill('');
    await page.screenshot({path:'verification/phone-home.png'});
    await homeTab('الأجزاء').click();
    await filter.fill('3');
    assert.match(await page.locator('.index-link').textContent(),/الجزء ٣/);
    await homeTab('الختمات').click();
    await select('إضافة ختمة');
    await select('حفظ الختمة');
    assert.ok(await page.getByRole('button',{name:/فتح الورد/}).isVisible());
    await homeTab('الملاحظات').click();
    assert.ok(await page.getByText('لا توجد ملاحظات محفوظة.').isVisible());
    await homeTab('المرجعيات').click();
    await select('العلامة');
    assert.match(await frame.getAttribute('aria-label'), /١$/);
    await open();
    for (const width of [320, 360, 420]) {
      await page.setViewportSize({ width, height: 900 });
      assert.ok(await page.locator('dialog button').evaluateAll(buttons =>
        buttons.every(button => button.scrollWidth <= button.clientWidth && button.scrollHeight <= button.clientHeight)));
    }
    await page.keyboard.press('Escape');
    await page.setViewportSize({ width:320, height:568 });
    await page.evaluate(() => {document.documentElement.style.fontSize='200%';});
    assert.ok(await page.locator('.phone').evaluate(el => el.getBoundingClientRect().bottom <= innerHeight));
    assert.ok(await page.locator('.reader-markers').evaluate(el => el.scrollWidth <= el.clientWidth));
    await assertCompleteArtwork(image);
    await open();
    await page.getByRole('tab',{name:'المزيد',exact:true}).click();
    const last = page.getByRole('button',{name:'فهرس السور',exact:true});
    await last.scrollIntoViewIfNeeded();
    const lastOption = await last.evaluate(el => ({
      item:el.getBoundingClientRect().toJSON(),
      list:el.closest('.choices').getBoundingClientRect().toJSON(),
      window:innerHeight
    }));
    assert.ok(lastOption.item.bottom <= Math.min(lastOption.list.bottom + 1,lastOption.window)
      && lastOption.item.top >= lastOption.list.top - 1, JSON.stringify(lastOption));
    await page.getByRole('button',{name:'إلغاء',exact:true}).click();
    await page.evaluate(() => {document.documentElement.style.fontSize='';});
    await page.setViewportSize({ width:420, height:900 });
    await open();
    await select('إلى صفحة');
    await select('الصفحة ٦٠٤');
    await page.waitForSelector('img[data-fitted="ink"]');
    await assertCompleteArtwork(image);
    await open();
    await select('المدينة · حفص · ١٤٤١هـ');
    await open();
    await select('قارئ التلاوة');
    await select('ياسر سلامة');
    await select('سرعة التلاوة · ١٠٠٪');
    await select('١٢٥٪');
    assert.ok(await page.getByRole('button', {name:'سرعة التلاوة · ١٢٥٪'}).isVisible());
    await select('مرات التشغيل · ١');
    await select('٣');
    assert.ok(await page.getByRole('button', {name:'مرات التشغيل · ٣'}).isVisible());
    await page.screenshot({ path: 'verification/phone-audio.png' });
    assert.deepEqual(errors, []);
    await checkStreamedRecitation(browser,url);
    await checkMobile(browser,url);
    await checkGesturesAndPlaces(browser,url);
    await checkFinishes(browser,url);
    console.log('Frame and popup verified: tap, RTL swipes, paper, theme, edition, bookmark, full-page/height fit, short 320px and 2× text.');
  } finally {
    await browser.close();
  }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
