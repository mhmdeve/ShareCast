package com.mhmdeve.fileserver

/** Minimal browser UI served at http://<server-ip>:<port>/ */
object WebUi {
    fun html(serverName: String): String {
        val safeName = serverName.replace("<", "").replace(">", "")
        return """
<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>$safeName — WiFi File Share</title>
<style>
body{font-family:system-ui,sans-serif;background:#0f172a;color:#f1f5f9;margin:0;padding:20px}
h1{font-size:22px} a{color:#38bdf8;text-decoration:none}
.row{display:flex;align-items:center;gap:12px;background:#1e293b;border-radius:12px;
 padding:14px;margin:8px 0;cursor:pointer}
.row .name{flex:1;word-break:break-all}.row .size{color:#94a3b8;font-size:13px}
button{background:#0284c7;color:#fff;border:0;border-radius:8px;padding:8px 14px;cursor:pointer}
#player{width:100%;max-height:70vh;background:#000;border-radius:12px;display:none;margin:12px 0}
#crumb{color:#94a3b8;margin:10px 0}
#mirror{display:none;max-width:100%;max-height:75vh;background:#000;border-radius:12px;margin:12px 0;cursor:pointer}
.bar{display:flex;gap:8px;flex-wrap:wrap;margin:10px 0}
</style></head><body>
<h1>📡 $safeName</h1>
<div class="bar">
<button onclick="toggleMirror()">🪞 Mirror screen</button>
<button onclick="control({action:'back'})">◀ Back</button>
<button onclick="control({action:'home'})">● Home</button>
<button onclick="control({action:'recents'})">■ Recents</button>
</div>
<img id="mirror" alt="Host screen (click to tap)">
<div id="crumb"></div>
<video id="player" controls playsinline></video>
<div id="list">Loading…</div>
<script>
var pw = sessionStorage.getItem('pw') || '';
var pwPrompted = false;
var currentPath = '';
function api(url){ return fetch(url,{headers:{'X-FileShare-Password':encodeURIComponent(pw)}}); }
function fileUrl(path,dl){ return '/api/file?path='+encodeURIComponent(path)
  +(dl?'&download=1':'')+(pw?'&pw='+encodeURIComponent(pw):''); }
function fmt(n){ if(n<0)return''; var u=['B','KB','MB','GB','TB'],i=0;
  while(n>=1024&&i<4){n/=1024;i++;} return n.toFixed(1)+' '+u[i]; }
function isVideo(name){ var ext=name.split('.').pop().toLowerCase();
  return ['mp4','mkv','avi','mov','webm','m4v','3gp','ts','m3u8'].indexOf(ext)>=0; }
function load(path){
  currentPath = path;
  document.getElementById('crumb').textContent = '/' + path;
  api('/api/list?path='+encodeURIComponent(path)).then(function(r){
    if(r.status===401){
      // Prompt once only: re-prompting on every 401 traps the user in an
      // endless prompt loop when the password is wrong or cancelled.
      if(pwPrompted){
        pw=''; sessionStorage.removeItem('pw');
        document.getElementById('list').textContent =
          'Wrong password. Reload the page to try again.';
        return null;
      }
      pwPrompted = true;
      pw = prompt('Server password:')||'';
      sessionStorage.setItem('pw',pw); return load(path); }
    return r.json();
  }).then(function(data){
    if(!data) return;
    var list = document.getElementById('list'); list.innerHTML='';
    if(path){
      var up=document.createElement('div'); up.className='row';
      up.innerHTML='<span>⬆️</span><span class="name">.. (up)</span>';
      up.onclick=function(){ load(path.split('/').slice(0,-1).join('/')); };
      list.appendChild(up);
    }
    data.entries.forEach(function(e){
      var row=document.createElement('div'); row.className='row';
      var icon = e.isDir ? '📁' : (isVideo(e.name) ? '🎬' : '📦');
      row.innerHTML='<span>'+icon+'</span><span class="name"></span><span class="size">'
        +(e.isDir?'':fmt(e.size))+'</span>';
      row.querySelector('.name').textContent=e.name;
      row.onclick=function(){
        if(e.isDir) load(e.path);
        else if(isVideo(e.name)){
          var v=document.getElementById('player');
          v.style.display='block'; v.src=fileUrl(e.path,false); v.play();
          window.scrollTo(0,0);
        } else { window.location=fileUrl(e.path,true); }
      };
      if(!e.isDir){
        var b=document.createElement('button'); b.textContent='⬇ Download';
        b.onclick=function(ev){ ev.stopPropagation(); window.location=fileUrl(e.path,true); };
        row.appendChild(b);
      }
      list.appendChild(row);
    });
    if(data.entries.length===0) list.textContent='This folder is empty.';
  }).catch(function(err){
    document.getElementById('list').textContent='Could not load: '+err;
  });
}
function control(payload){
  fetch('/api/control',{method:'POST',
    headers:{'Content-Type':'application/json',
      'X-FileShare-Password':encodeURIComponent(pw)},
    body:JSON.stringify(payload)}).then(function(r){
      if(!r.ok) return r.text().then(function(t){ alert(t); });
    }).catch(function(e){ alert('Control failed: '+e); });
}
function toggleMirror(){
  var img=document.getElementById('mirror');
  if(img.style.display==='block'){ img.style.display='none'; img.src=''; return; }
  img.src='/api/screen'+(pw?'?pw='+encodeURIComponent(pw):'');
  img.style.display='block';
  img.onerror=function(){ img.style.display='none';
    alert('Host is not sharing their screen yet.'); };
}
document.getElementById('mirror').addEventListener('click',function(ev){
  var r=ev.target.getBoundingClientRect();
  control({action:'tap',
    x:(ev.clientX-r.left)/r.width, y:(ev.clientY-r.top)/r.height});
});
load('');
</script></body></html>
""".trimIndent()
    }
}
