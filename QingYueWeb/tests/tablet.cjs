const {chromium}=require(process.env.QY_PLAYWRIGHT_MODULE||'playwright');
const assert=require('node:assert/strict');const fs=require('node:fs');fs.mkdirSync('test-results',{recursive:true});
const url=process.env.QY_TEST_URL||'http://127.0.0.1:5180/';
async function assertWidePreviewAlignment(page) {
 const preview = page.locator('[data-preview-page="1"]');
 await preview.locator('svg text').waitFor({state:'attached'});
 const offset = await preview.evaluate(element => {
  const bitmap = element.querySelector('canvas').getBoundingClientRect();
  const overlay = element.querySelector('svg').getScreenCTM();
  return {x:overlay.e - bitmap.left, y:overlay.f - bitmap.top, ratio:bitmap.width / bitmap.height};
 });
 assert(Math.abs(offset.ratio - 4) < .05, 'fixture renders a 4:1 landscape thumbnail');
 assert(Math.abs(offset.x) <= 1 && Math.abs(offset.y) <= 1, 'thumbnail annotation and bitmap origins coincide');
}
(async()=>{
 const browser=await chromium.launch({headless:true,channel:'msedge'}),pad=await browser.newContext({viewport:{width:1194,height:834},hasTouch:true}),page=await pad.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));
 await page.goto(url);await page.waitForFunction(()=>document.getElementById('library-count').textContent.includes('0 个文件夹'));
 await page.evaluate(async()=>{const s=await import('./store.mjs'),p=await PDFLib.PDFDocument.create();p.addPage([800,200]);p.addPage([595,842]);const blob=new Blob([await p.save()],{type:'application/pdf'});await s.saveFolder({id:'study',name:'学习',parentId:''});await s.saveFolder({id:'math',name:'数学',parentId:'study'});const d=s.blankDocument('平板笔记',blob,'math',2,await s.sha256(blob));d.isNote=true;d.annotations={1:[{id:'text',type:'text',color:'#302820',text:'跨设备保留的中文笔记',x:.12,y:.12,size:.028}],2:[{id:'stroke',type:'stroke',color:'#cc6320',opacity:1,width:.008,points:[[.2,.2],[.7,.6]]}]};d.bookmarks=[2];await s.insertDocument(d);});
 await page.reload();await page.locator('#library-tree').getByRole('button',{name:'▰ 数学',exact:true}).click();await page.getByRole('button',{name:/笔记 平板笔记/}).waitFor();await page.screenshot({path:'test-results/ipad-library-landscape.png',fullPage:true});
 for(const size of [{width:834,height:1194},{width:1194,height:834}]){await page.setViewportSize(size);assert(await page.locator('#library-sidebar').isVisible());assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'library horizontal overflow');}
 await page.getByRole('button',{name:/笔记 平板笔记/}).click();await page.locator('#page-rail svg text').waitFor();await page.waitForFunction(()=>document.getElementById('pdf-canvas').width>0&&document.getElementById('busy').hidden);
 await assertWidePreviewAlignment(page);
 await page.screenshot({path:'test-results/ipad-reader-landscape.png',fullPage:true});
 const oldWidth=await page.locator('#page-stage').evaluate(e=>e.getBoundingClientRect().width);await page.locator('#reader-page-toggle').click();await page.waitForFunction(w=>document.getElementById('page-stage').getBoundingClientRect().width>w+100,oldWidth);assert(!(await page.locator('#page-sidebar').isVisible()));
 await page.locator('#reader-page-toggle').click();await page.locator('#page-rail svg text').waitFor();await page.getByRole('button',{name:'预览第 2 页',exact:true}).click();await page.waitForFunction(()=>document.getElementById('page-input').value==='2');
 await page.setViewportSize({width:834,height:1194});await page.waitForFunction(()=>Math.abs(document.getElementById('page-stage').getBoundingClientRect().width-(document.getElementById('page-scroll').clientWidth-20))<2);assert(await page.locator('#page-sidebar').isVisible());await assertWidePreviewAlignment(page);await page.screenshot({path:'test-results/ipad-reader-portrait.png',fullPage:true});
 await page.locator('#rail-add-page').click();await page.waitForFunction(()=>document.getElementById('page-total').textContent==='/ 3'&&document.getElementById('busy').hidden);await page.locator('#reader-back').click();
 const backup=await page.evaluate(async()=>Array.from(new Uint8Array(await (await (await import('./backup.mjs')).createBackup()).arrayBuffer())));
 const phone=await browser.newContext({viewport:{width:390,height:844},isMobile:true,hasTouch:true}),mobile=await phone.newPage();mobile.on('pageerror',e=>errors.push(e.message));await mobile.goto(url);await mobile.waitForFunction(()=>document.getElementById('library-count').textContent.includes('0 个文件夹'));
 const restored=await mobile.evaluate(async bytes=>{const b=await import('./backup.mjs'),s=await import('./store.mjs');const count=await b.restoreBackup(new Blob([new Uint8Array(bytes)]));const docs=await s.listDocuments(),folders=await s.listFolders();return {count,pages:docs[0].pages,text:docs[0].annotations[1][0].text,ink:docs[0].annotations[2][0].points,bookmarks:docs[0].bookmarks,folderNames:folders.map(f=>f.name)};},backup);
 assert.equal(restored.count,1);assert.equal(restored.pages,3);assert.equal(restored.text,'跨设备保留的中文笔记');assert.deepEqual(restored.ink,[[.2,.2],[.7,.6]]);assert.deepEqual(restored.bookmarks,[2]);assert(restored.folderNames.includes('数学'));
 await mobile.reload();assert(!(await mobile.locator('#library-sidebar').isVisible()));assert(await mobile.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
 const returnBackup=await mobile.evaluate(async()=>Array.from(new Uint8Array(await (await (await import('./backup.mjs')).createBackup()).arrayBuffer())));const again=await browser.newContext({viewport:{width:834,height:1194}}),other=await again.newPage();await other.goto(url);await other.waitForFunction(()=>document.getElementById('library-count').textContent.includes('0 个文件夹'));assert.equal(await other.evaluate(async bytes=>(await import('./backup.mjs')).restoreBackup(new Blob([new Uint8Array(bytes)])),returnBackup),1);
 assert.deepEqual(errors,[]);console.log('PASS iPad landscape/portrait layout, no horizontal overflow, sidebar collapse redraw, annotated page previews, page selection/addition, iPad→iPhone→iPad backup transfer; desktop Chromium only');await browser.close();
})().catch(e=>{console.error(e);process.exit(1);});
