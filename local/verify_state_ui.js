// Optional loopback UI checks. Requires installed Chrome and playwright-core.
const {chromium} = require('playwright-core');
const {randomUUID} = require('crypto');
const assert = require('assert').strict;
const base='http://127.0.0.1:8082/it/', app=base+'bdap/bdapApp/';
(async()=>{
 const browser=await chromium.launch({channel:'chrome',headless:true});
 try {
  const page=await browser.newPage({viewport:{width:1580,height:950}});
  await page.route('**/*',r=>r.request().url().startsWith(base)?r.continue():r.abort());
  page.setDefaultTimeout(8000);
  const req=page.request;
  const send=async (url,data,multipart=false)=>{
   const res=await req.post(url,multipart?{multipart:data}:{form:data});
   const result=await res.json();
   assert.equal(result.code,0,JSON.stringify(result).substring(0,130));return result;
  };
  async function login(user) {
   await page.context().clearCookies();
   await send(base+'login',{username:user,password:'BocitDemo8!',rememberMe:'false'});
  }
  await login('admin');
  const i=(await send(app+'add',{requestId:randomUUID(),formId:'1',bizId:'2',1:'页面回归',2:'测试'},true)).data;
  console.log('UI sample',i);
  for(const [user,field,action,positive,negative] of [['reviewer',3,2,'#accept','#reject'],['operator',6,5,'#finish','#amend']]){
   await login(user);
   const row=(await send(app+'listPending',{pageSize:100,pageNum:1})).rows.find(r=>r.id===i);
   await send(app+'claim/'+i, {version:row.version,taskId:row.taskId,requestId:randomUUID()});
   const owned=(await send(app+'listProcessing',{pageSize:100,pageNum:1})).rows.find(r=>r.id===i);
   console.log(user,owned.params.canApprove,owned.version);
   await page.goto(app+'processing');
   const select=page.locator('#bootstrap-table tbody tr').filter({hasText:row.refNo}).locator('input[type=checkbox]');
   await select.waitFor({state:'attached'});
   assert.equal(await select.isDisabled(),user==='operator');
   await page.goto(app+'detail/'+i);
   await page.locator(positive).waitFor({state:'visible'});
   assert(await page.locator(negative).isDisabled());
   const input=page.locator('[name="'+field+'"]');
   await input.fill('操作测试');
   assert(await page.locator(negative).isEnabled());
   await input.fill('  ');
   assert(await page.locator(negative).isDisabled());
   console.log('PASS',user,'batch checkbox, actions, reason validation');
   await send(app+'submit-check-form/'+i+'/1/'+action,{version:owned.version,taskId:owned.taskId,requestId:randomUUID(),[field]:'操作测试'});
  }
  await login('admin');
  const done=(await send(app+'list',{id:i,pageNum:1,pageSize:1})).rows[0];
  assert.equal(done.status,'c');
  console.log('PASS',i,'completed');
 } finally {await browser.close();}
})().catch(e=>{console.error(e.message);process.exitCode=1;});
