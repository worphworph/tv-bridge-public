(function(action,chosen) {
 try {
  function ownedSearch(){
   var form=document.getElementById&&document.getElementById('search');
   var query=form&&form.tagName==='FORM'&&form.querySelector('#query');
   var chooser=form&&query&&query.tagName==='INPUT'&&form.querySelector('summary.engine-compact');
   return chooser&&form.contains(query)&&form.contains(chooser)?{form:form,query:query,chooser:chooser}:null;
  }
  // Explicit native IME exit: release the exact authored search input's caret
  // before measuring the restored page. Never blur arbitrary page controls.
  if(action===11){
   var edited=ownedSearch();
   if(edited&&document.activeElement===edited.query&&typeof edited.query.blur==='function')edited.query.blur();
  }
  var vv=window.visualViewport;if(vv&&Math.abs(vv.scale-1)>0.02)return null;
  var w=vv?vv.width:window.innerWidth,h=vv?vv.height:window.innerHeight,ox=vv?vv.offsetLeft:0,oy=vv?vv.offsetTop:0;
  if(!(w>0&&h>0))return null;
  var key=Symbol.for('tvbridge.local.home.geometry.v62');
  var s=window[key]||(window[key]={ids:new WeakMap(),nodes:new Map(),next:1,selected:null,clicked:null,clickedPref:null});
  // Derive the owned Home's authored hover rules once, without persisting an edit.
  if(!s.paint)s.paint=function(targetId){
   var node=targetId>0?s.nodes.get(targetId):null;
   // The authored search pill has separate input and chooser focus states.
   // Keep geometry/OK bound to the actual interactive node, but paint the
   // enclosing rounded form for the query, never the input's square outline.
   var owned=ownedSearch(),pill=owned&&owned.form,query=owned&&owned.query,chooser=owned&&owned.chooser;
   var visual=node===query&&pill?pill:node;
   if(s.painted&&s.painted!==visual)s.painted.removeAttribute('data-tvbridge-home-selected');
   s.painted=null;
   if(s.searchPill&&s.searchPill!==pill)s.searchPill.removeAttribute('data-tvbridge-home-search-mode');
   s.searchPill=null;
   if(!node||node.isConnected===false){
    s.selected=null;
    if(pill)pill.removeAttribute('data-tvbridge-home-search-mode');
    return;
   }
   s.selected=node;
   if(pill){
    var mode=node===query?'field':node===chooser?'chooser':pill.contains(node)?'menu':'outside';
    // A real provider click focuses summary via the page's own handler.
    // Clear mismatched actual DOM focus even if the cached geometry snapshot
    // predates the click/focus event. Never focus another node or start IME.
    var active=document.activeElement;
    if(active&&pill.contains(active)&&active!==pill&&active!==node&&!node.contains(active)&&typeof active.blur==='function')active.blur();
    pill.setAttribute('data-tvbridge-home-search-mode',mode);s.searchPill=pill;
   }
   if(!s.paintStyle||s.paintStyle.isConnected===false){
    var rules=[],count=0,tileTransform='',tileTransition='';
    // Only copy the authored tile's motion, not its layout, colours or border.
    // Keep comma-separated CSS timing functions intact.
    function transitionParts(value){
     var parts=[],start=0,depth=0;
     for(var k=0;k<value.length;k++){
      if(value[k]==='(')depth++;else if(value[k]===')')depth--;
      else if(value[k]===','&&depth===0){parts.push(value.slice(start,k).trim());start=k+1;}
     }
     parts.push(value.slice(start).trim());return parts;
    }
    function collect(list,wrappers){
     if(!list||wrappers.length>4)return;
     for(var j=0;j<list.length&&count<256;j++){
      var rule=list[j];count++;
      if(!wrappers.length&&rule.selectorText&&rule.style&&typeof rule.style.getPropertyValue==='function'&&
         rule.selectorText.split(',').some(function(sel){return /^(?:a)?\.tile(?:$|[:.\[])/.test(sel.trim());})){
       if(rule.selectorText.indexOf(':hover')>=0){
        var motion=rule.style.getPropertyValue('transform').trim();
        if(motion&&motion.length<=160&&!/[;{}]/.test(motion))tileTransform=motion;
       }else{
        var transition=transitionParts(rule.style.getPropertyValue('transition')).find(function(x){return /^transform\s/.test(x);});
        if(transition&&transition.length<=160&&!/[;{}]/.test(transition))tileTransition=transition;
       }
      }
      if(rule.selectorText&&rule.selectorText.indexOf(':hover')>=0&&rule.style){
       var css=rule.selectorText.replace(/:hover\b/g,'[data-tvbridge-home-selected]')+'{'+rule.style.cssText+'}';
       for(var k=wrappers.length-1;k>=0;k--)css=wrappers[k]+'{'+css+'}';
       rules.push(css);
      }else if(rule.cssRules&&rule.conditionText){
       var kind=rule.cssText.indexOf('@media')===0?'@media':rule.cssText.indexOf('@supports')===0?'@supports':null;
       if(kind)collect(rule.cssRules,wrappers.concat(kind+' '+rule.conditionText));
      }
     }
    }
    for(var i=0;i<(document.styleSheets||[]).length&&count<256;i++){
     try{collect(document.styleSheets[i].cssRules,[]);}catch(_){}
    }
    var style=document.createElement('style');
    // Generic owned Home edits retain the existing visual fallback. The
    // recognized authored pill paints its form instead of its query input.
    var fallback='input[data-tvbridge-home-selected]:not([type=radio]):not([type=checkbox]),textarea[data-tvbridge-home-selected]{outline:2px solid currentColor!important;outline-offset:-2px!important}';
    var pillRules=[
     '#search[data-tvbridge-home-search-mode="field"]{outline-color:var(--tvbridge-focus,currentColor)!important}',
     '#search[data-tvbridge-home-search-mode]:not([data-tvbridge-home-search-mode="field"]){outline-color:transparent!important}',
     '#search[data-tvbridge-home-search-mode]:not([data-tvbridge-home-search-mode="chooser"]) .engine-compact{outline-color:transparent!important;background:transparent!important}',
     '#search[data-tvbridge-home-search-mode="chooser"] .engine-compact[data-tvbridge-home-selected]{outline:2px solid var(--tvbridge-focus,currentColor)!important;outline-offset:-2px!important}',
     '#search[data-tvbridge-home-search-mode] #query{outline:none!important;box-shadow:none!important}'
    ].join('\n');
    var motionRules=tileTransform&&tileTransition?
     '\n#search{transition:outline-color .16s ease,box-shadow .16s ease,'+tileTransition+'}'+
     '\n#search[data-tvbridge-home-search-mode="field"]{transform:'+tileTransform+'}'+
     '\n@media(prefers-reduced-motion:reduce){#search{transition:none}}':'';
    style.textContent=(rules.join('\n')||':where([data-tvbridge-home-selected]){outline:2px solid currentColor;outline-offset:-2px}')+'\n'+fallback+'\n'+pillRules+motionRules;
    (document.head||document.documentElement).appendChild(style);s.paintStyle=style;
   }
   visual.setAttribute('data-tvbridge-home-selected','');s.painted=visual;
  };
  function id(e){if(!e)return 0;var n=s.ids.get(e);if(!n){n=s.next++;if(n>1000000000)throw Error('id');s.ids.set(e,n);}return n;}
  function marked(e){var c=e&&e.tagName==='LABEL'?e.control:e;return c&&c.tagName==='INPUT'&&
   (c.type||'').toLowerCase()==='radio'&&!c.disabled&&c.getAttribute('data-tvbridge-pref')==='search-engine'?c:null;}
  function token(c){return c&&/^[A-Za-z0-9_-]{1,32}$/.test(c.value||'')?c.value:null;}
  var owned=ownedSearch();
  function measure(e){
   // The authored pill is two TV focus areas. Its provider link is an actual
   // mouse/touch target, but not a separate D-pad stop at arbitrary widths.
   if(owned&&e&&e.tagName==='A'&&owned.form.contains(e)&&
      e.classList&&e.classList.contains('search-go'))return null;
   if(!e||!e.isConnected && e.isConnected!==undefined)return null;
   var type=(e.type||'').toLowerCase(),c=e.tagName==='LABEL'?e.control:null;
   var label=c&&!c.disabled&&/^(radio|checkbox)$/i.test(c.type||'')&&!!e.closest('details[open]');
   if(e.disabled||e.closest('[hidden],[inert],[aria-hidden="true"],[aria-disabled="true"]')||
    (e.tabIndex<0&&!label)||(e.tagName==='INPUT'&&type==='hidden')||(e.tagName==='LABEL'&&!label)||
    (e.tagName==='INPUT'&&/^(radio|checkbox)$/.test(type)&&e.labels&&e.labels.length&&e.closest('details[open]')))return null;
   var css=getComputedStyle(e);if(css.display==='none'||css.visibility!=='visible'||Number(css.opacity)<=0||css.pointerEvents==='none')return null;
   var b=e.getBoundingClientRect(),l=Math.max(b.left,ox),t=Math.max(b.top,oy),r=Math.min(b.right,ox+w),d=Math.min(b.bottom,oy+h);
   if(r-l<18||d-t<14)return null;
   var hit=document.elementFromPoint((l+r)/2,(t+d)/2);if(!hit||!(hit===e||e.contains(hit)))return null;
   var edit=e.tagName==='TEXTAREA'||(e.tagName==='INPUT'&&/^(text|search|email|url|tel|number|password)$/.test(type));
   var search=edit&&(type==='search'||e.getAttribute('role')==='searchbox'||
    (/^(q|query|search|search_query|searchquery)$/i.test(e.name||'')||/^(search|search[-_]?input|search[-_]?box|search[-_]?field|query)$/i.test(e.id||''))&&
    (!!e.closest('form[role="search"],[role="search"]')||/search|szukaj|wyszukaj/i.test((e.getAttribute('aria-label')||'')+' '+(e.getAttribute('placeholder')||''))));
   var details=e.closest('details');
   var part=owned?(e===owned.query?1:e===owned.chooser?2:0):0;
   return {id:id(e),part:part,l:l-ox,t:t-oy,r:r-ox,b:d-oy,edit:edit,search:search,
    link:(e.tagName==='A'&&e.hasAttribute('href'))||e.getAttribute('role')==='link',
    details:id(details),detailsOpen:!!(details&&details.open),summary:e.tagName==='SUMMARY'};
  }
  var current=chosen>0?s.nodes.get(chosen):s.selected;
  if(action===9){var prev=s.nodes.get(chosen),a=document.activeElement;if(prev&&a&&(a===prev||prev.contains(a))&&typeof a.blur==='function')a.blur();return null;}
  if(action===10){var checked=marked(s.clickedPref);return {prefToken:checked&&checked.checked?token(checked):null};}
  if(action===5){
   // Revalidate the exact selected live node; never search for a substitute to click.
   var target=s.nodes.get(chosen),live=measure(target);if(!live)return null;
   s.selected=target;s.clicked=target;
   var candidate=marked(target);
   if(candidate)s.clickedPref=target;
   return {w:w,h:h,target:live,prefMarked:!!candidate,prefToken:token(candidate)};
  }
  var preference=__HOME_PREF__,restoreFound=action===0&&typeof preference==='string'&&/^[A-Za-z0-9_-]{1,32}$/.test(preference);
  if(restoreFound)window.dispatchEvent(new CustomEvent('tvbridge:home-search-preference',{detail:preference}));
  var owner=current&&current.closest('details'), dismissed=false;
  // On returning from native chrome the previous menu may still be open.
  // Close only the exact previously owned details, not arbitrary page dialogs.
  if(action===7||(action===0&&chosen>0&&owner&&owner.open)){
   if(owner&&owner.open){owner.open=false;dismissed=true;}
   else if(action===7){dismissed=true;} // close is idempotent if already closed
  }
  var list=document.querySelectorAll('input,button,a[href],select,textarea,summary,label,[role="button"],[role="link"],[tabindex]');
  var hits=[],nodes=new Map(),selected=null,focused=0,ack=false;
  for(var i=0;i<Math.min(list.length,128);i++){
   var e=list[i];
   // A persisted provider radio can be checked while its closed details hides it.
   if(restoreFound){var restoreRadio=marked(e);if(restoreRadio&&restoreRadio.checked&&token(restoreRadio)===preference)ack=true;}
   var m=measure(e);if(!m)continue;hits.push(m);nodes.set(m.id,e);
   if(e===current)selected=m;
   if(document.activeElement===e||e.contains(document.activeElement))focused=m.id;

  }
  // Opening a details menu selects the currently checked visible option, not
  // its summary. No provider changes until the user explicitly presses OK.
  if(action===6&&owner&&owner.open&&current&&current.tagName==='SUMMARY'){
   var options=hits.filter(function(m){return m.details===id(owner)&&m.detailsOpen&&!m.summary;});
   var checkedOption=options.find(function(m){
    var e=nodes.get(m.id),c=e.tagName==='LABEL'?e.control:e;
    return c&&c.tagName==='INPUT'&&/^(radio|checkbox)$/i.test(c.type||'')&&c.checked;
   });
   selected=checkedOption||options[0]||selected;
  }
  // A checked option may disappear with its closed details; its own summary is the fallback.
  if(owner&&(dismissed||!selected))selected=hits.find(function(m){var e=nodes.get(m.id);return m.summary&&e.parentElement===owner;})||selected;
  var searches=hits.filter(function(m){return m.search;});
  if(dismissed&&searches.length===1)selected=searches[0];
  // If a known open details was selected, never leave its group by geometry.
  if(owner&&owner.open&&(!selected||!selected.detailsOpen)){
   selected=hits.find(function(m){var e=nodes.get(m.id);return m.summary&&e.parentElement===owner;})||null;
  }
  if(((action===0&&chosen===0)||action===11)||!selected){
   if(searches.length!==1)return null;selected=searches[0];
  }
  s.nodes=nodes;s.selected=nodes.get(selected.id);
  var checked=action===6?marked(s.clicked):null;
  return {w:w,h:h,target:selected,items:hits,focused:focused,prefMarked:false,
   prefToken:checked&&checked.checked?token(checked):null,restoreFound:restoreFound,restoreAck:ack};
 }catch(_){return null;}
})(__ACTION__,__TARGET__)
