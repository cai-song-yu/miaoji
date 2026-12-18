// The two previews use the same tap, drag and edge thresholds as the Android shortcut.
function bindShortcut(phone, selector, enabled, single, manual) {
 let press, tap
 function cancel(){
  clearTimeout(press?.wait);clearTimeout(tap)
  if(press){
   press.btn.style.left=press.left+'px'
   press.btn.style.top=press.top+'px'
  }
  press=tap=null
 }
 phone.addEventListener('pointerdown',e=>{
  if(!enabled())return
  if(press){cancel();return}
  const btn=e.target.closest(selector)
  if(!btn||!e.isPrimary||e.button!==0)return
  const double=!!tap
  cancel()
  btn.setPointerCapture(e.pointerId)
  press={btn,x:e.clientX,y:e.clientY,left:btn.offsetLeft,top:btn.offsetTop,fold:btn.classList.contains('fold'),
   time:e.timeStamp,double,scale:phone.getBoundingClientRect().width/phone.offsetWidth}
  if(!press.fold)press.wait=setTimeout(()=>{press=null;manual()},1000)
 })
 function move(e){
  const p=press
  p.dx=(e.clientX-p.x)/p.scale
  p.dy=(e.clientY-p.y)/p.scale
  if(!p.moved&&Math.max(Math.abs(p.dx),Math.abs(p.dy))<=8)return
  clearTimeout(p.wait)
  p.moved=true
  const b=p.btn
  if(!p.fold)b.style.left=Math.max(0,Math.min(phone.clientWidth-b.offsetWidth,p.left+p.dx))+'px'
  b.style.top=Math.max(12,Math.min(phone.clientHeight-b.offsetHeight-12,p.top+p.dy))+'px'
 }
 phone.addEventListener('pointermove',e=>{if(press)move(e)})
 phone.addEventListener('pointercancel',cancel)
 phone.addEventListener('pointerup',e=>{
  if(!press)return
  move(e)
  const {btn,dx,dy,fold,moved,double,time,wait}=press
  clearTimeout(wait);press=null
  const gap=phone.clientWidth-btn.offsetWidth-btn.offsetLeft
  const left=btn.offsetLeft<gap
  const outward=left?-dx:dx, dist=Math.min(btn.offsetLeft,gap)
  if(fold){
   if(moved&&(-outward<22||-outward<=Math.abs(dy)))return
   btn.classList.remove('fold')
   btn.style.left=(left?16:phone.clientWidth-btn.offsetWidth-16)+'px'
  }else if(!moved){
   if(double)manual()
   else tap=setTimeout(()=>{tap=null;if(btn.isConnected&&!btn.hidden)single()},300)
  }else if(dist<=12&&outward>4||dist<=64&&outward>=32&&outward>Math.abs(dy)*1.5&&e.timeStamp-time<=220){
   btn.classList.add('fold')
   btn.classList.toggle('edgeRight',!left)
   btn.style.left=(left?0:phone.clientWidth-btn.offsetWidth)+'px'
  }
 })
 return cancel
}
