// Shared by the ledger and floating-window previews. Values are integer cents.
const cardNames = ['ice','rose','hill','butter','orbit']
const monthAsset = i => '../miaoji/app/src/main/res/drawable-nodpi/month_'+cardNames[i]+'.png'
function monthlyCard(i,label,cost,income,hidden){
 const format=n=>hidden?'••••':(n/100).toLocaleString('en-US',{minimumFractionDigits:2,maximumFractionDigits:2})
 const value=(n,cls)=>{
  const text=format(n),w=cls==='major'?(i===4?48:i===2?54:61):35
  return `<span class="${cls}" style="--fit:${w/(text.length*.56+.55)}cqw">${hidden?'':'<i>¥</i>'}${text}</span>`
 }
 return `<div class="mc" data-part="月度卡片"><div class="mcCard ${cardNames[i]}" style="background-image:url('${monthAsset(i)}')">
 <button data-do="month" class="mcDate">${label}支出<svg width="12" height="12" viewBox="0 0 12 12"><path d="M2 4l4 4 4-4" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round"/></svg></button>
 ${value(cost,'major')}<div class="mcFacts"><div>本月收入${value(income,'minor')}</div><div>本月结余${value(income-cost,'minor')}</div></div>
 </div></div>`
}
