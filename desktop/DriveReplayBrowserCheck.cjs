const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const root=path.resolve(__dirname,'..');
const runtime=process.env.USERPROFILE+'/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright';
const {chromium}=require(runtime);
const encode=text=>Buffer.from(text,'ascii').toString('base64');
const header='phone_elapsed_ms,mode,rpm,ecu_boost_psi,mph\n';
const a=header+'1000,Fueling,800,1,0\n2000,Fueling,1500,,10\n3000,Fueling,2400,19,30\n';
const b=header+'70000,Tuner,900,3,0\n71000,Tuner,1800,8,15\n';
async function main(){
 const browser=await chromium.launch({channel:'chrome',headless:true});
 try{
  const page=await browser.newPage({viewport:{width:390,height:820}});
  const errors=[];page.on('pageerror',e=>errors.push(e.message));
  const template=fs.readFileSync(path.join(root,'tools/DriveLab.html'),'utf8');
  await page.setContent(template.replace('/*GT_SAVED_DRIVES*/ null', JSON.stringify([encode(a),encode(b)])));
  const seek=async x=>page.locator('#cursor').evaluate((e,v)=>{e.value=v;e.dispatchEvent(new Event('input'));},x);
  assert.match(await page.locator('#sa').innerText(),/3 RPM samples/);
  assert.match(await page.locator('#sb').innerText(),/2 RPM samples/);
  assert.ok(await page.locator('#a').isHidden());
  await seek(0.8); assert.match(await page.locator('#aa').innerText(), /1$/);
  await seek(1.8); assert.match(await page.locator('#aa').innerText(), /—$/);
  await seek(2); assert.match(await page.locator('#aa').innerText(), /19$/);
  await seek(0); await page.locator('#play').click();
  await page.waitForFunction(()=>Number(document.querySelector('#cursor').value)>0);
  await page.locator('#play').click();
  const at=await page.locator('#cursor').inputValue();
  await page.waitForTimeout(150);
  assert.equal(await page.locator('#cursor').inputValue(),at);
  if(process.env.GT_CSV_TEST){
   const captured=fs.readFileSync(process.env.GT_CSV_TEST,'ascii');
   await page.goto('about:blank');
   await page.setContent(template.replace('/*GT_SAVED_DRIVES*/ null',JSON.stringify([encode(captured),""])));
   assert.match(await page.locator('#sa').innerText(),/RPM samples/);
   assert.doesNotMatch(await page.locator('#sa').innerText(),/No valid RPM rows/);
   assert.ok(await page.locator('#a').isHidden());
   assert.ok(await page.locator('#axis').isVisible());
  }
  assert.deepEqual(errors,[]);
  console.log('PASS in-app replay payload, two saved drives, no future sample, blank gaps, play and pause');
 }finally{await browser.close()}
}
main().catch(e=>{console.error(e);process.exitCode=1});


