package com.phlox.tvwebbrowser.activity.main

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.*

/** Local TV menu. No web page, remote command, clipboard injection or auto-connect. */
class BridgeVpnActivity : BridgeLocalActivity() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    private lateinit var panel:LinearLayout
    private lateinit var status:TextView
    private lateinit var list:LinearLayout
    private var busy=false
    private var pending:String?=null
    private val buttons=mutableListOf<Button>()
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if(!BridgeVpn.allowed()){finish();return}
        panel=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(40,24,40,24)}
        setContentView(ScrollView(this).apply{addView(panel)})
        panel.addView(TextView(this).apply{text="TV Bridge — VPN";textSize=24f})
        panel.addView(TextView(this).apply{text="Własne profile WireGuard. Tunel tylko dla TV Bridge, w tym ChatGPT i lektora. Nie jest to katalog serwerów VPNify. Połączenie nie uruchamia się automatycznie."})
        status=TextView(this);panel.addView(status)
        list=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL};panel.addView(list)
        button(panel,"Importuj autoryzowany profil .conf"){
            val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            try{startActivityForResult(intent,101)}catch(_:Exception){status.text="Brak systemowego wyboru plików."}
        }
        button(panel,"Rozłącz tunel TV Bridge"){runTask("Rozłączono"){BridgeVpn.disconnect()}}
        button(panel,"Odśwież stan połączenia"){refresh()}
        button(panel,"Usuń wszystkie profile i rozłącz"){
            AlertDialog.Builder(this).setTitle("Wyłączyć VPN i usunąć zapisane profile?")
                .setNegativeButton("Anuluj",null).setPositiveButton("Usuń"){_,_->runTask("Usunięto profile"){BridgeVpn.forgetAll(this)}}.show()
        }
        button(panel,"Otwórz oficjalną aplikację VPNify (zewnętrzna)"){
            val i=packageManager.getLaunchIntentForPackage("com.vpn.free.hotspot.secure.vpnify")
            if(i==null)status.text="VPNify nie jest zainstalowane."
            else try {startActivity(i)} catch(_:Exception){status.text="Nie udało się otworzyć aplikacji."}
        }
        button(panel,"Ustawienia VPN Androida — odzyskiwanie"){
            try{startActivity(Intent(Settings.ACTION_VPN_SETTINGS))}catch(_:Exception){status.text="Ustawienia VPN niedostępne na tym urządzeniu."}
        }
        button(panel,"Powrót do przeglądarki"){finish()}
        refresh()
    }
    private fun button(parent:LinearLayout,label:String,action:()->Unit){
        parent.addView(Button(this).apply{
            text=label;isFocusable=true;isEnabled=!busy
            setOnClickListener{if(!busy && BridgeVpn.allowed())action()}
            buttons.add(this)
        })
    }
    private fun setBusy(value:Boolean){busy=value;buttons.forEach{it.isEnabled=!value}}
    private suspend fun render(notice:String){
        val (names,s)=withContext(Dispatchers.IO){BridgeVpn.profiles(this@BridgeVpnActivity) to BridgeVpn.status()}
        val now=System.currentTimeMillis()
        val recent=s.handshake>0 && now-s.handshake in 0..180000
        status.text=notice+"\n"+when {
            !s.up->"Tunel TV Bridge wyłączony"
            recent->"Tunel aktywny: "+s.name+" — niedawny handshake; RX "+s.rx+" B, TX "+s.tx+" B"
            else->"Tunel uruchomiony: "+s.name+" — połączenie z serwerem niepotwierdzone"
        }
        for(i in 0 until list.childCount)(list.getChildAt(i) as? Button)?.let{buttons.remove(it)}
        list.removeAllViews()
        for(name in names)button(list,name){
            AlertDialog.Builder(this).setTitle(name).setItems(arrayOf("Połącz","Usuń profil")){_,which->
                if(which==0)requestConnect(name) else runTask("Usunięto profil"){BridgeVpn.remove(this,name)}
            }.show()
        }
    }
    private fun runTask(message:String,work:()->Unit){
        if(busy || !BridgeVpn.allowed())return
        setBusy(true)
        scope.launch{
            try {
                withContext(Dispatchers.IO){work()}
                render(message)
            } catch(e:CancellationException){throw e}
            catch(_:Exception){
                status.text="Operacja nie powiodła się. Sprawdź uprawnienia, profil lub aktywny VPN. Możesz rozłączyć tunel w ustawieniach Androida."
            } finally {setBusy(false)}
        }
    }
    private fun refresh()=runTask(""){}
    private fun requestConnect(name:String){
        AlertDialog.Builder(this).setTitle("Połączyć: $name?")
            .setMessage("Android obsługuje jeden aktywny VPN. Najpierw rozłącz inne VPN. Nie przełączamy ich automatycznie.")
            .setNegativeButton("Anuluj",null).setPositiveButton("Połącz"){_,_->
                if(!BridgeVpn.allowed())return@setPositiveButton
                try{
                    if(BridgeVpn.otherVpnVisible(this)){status.text="Rozłącz najpierw aktywny VPN.";return@setPositiveButton}
                    val i=VpnService.prepare(this)
                    if(i==null)runTask("Uruchomiono tunel"){BridgeVpn.connect(this,name)}
                    else{pending=name;startActivityForResult(i,102)}
                }catch(_:Exception){pending=null;status.text="Nie udało się uzyskać zgody Androida."}
            }.show()
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(!BridgeVpn.allowed()){pending=null;return}
        if(requestCode==102){
            val name=pending;pending=null
            if(resultCode==Activity.RESULT_OK && name!=null)runTask("Uruchomiono tunel"){BridgeVpn.connect(this,name)}
        }else if(requestCode==101 && resultCode==Activity.RESULT_OK){
            val uri=data?.data ?: return
            val field=EditText(this).apply{hint="Nazwa kraju / serwera";isSingleLine=true}
            AlertDialog.Builder(this).setTitle("Nazwa profilu").setView(field).setNegativeButton("Anuluj",null)
                .setPositiveButton("Importuj"){_,_->
                    val name=field.text.toString().trim()
                    runTask("Zapisano profil"){
                        val bytes=contentResolver.openInputStream(uri)?.use{input->
                            val out=java.io.ByteArrayOutputStream()
                            val buf=ByteArray(4096)
                            while(true){val n=input.read(buf);if(n<0)break
                                require(out.size()+n<=BridgeVpn.MAX_PROFILE_BYTES)
                                out.write(buf,0,n)}
                            buf.fill(0);out.toByteArray()
                        } ?: error("unavailable")
                        try{BridgeVpn.add(this,name,String(bytes,Charsets.UTF_8))}finally{bytes.fill(0)}
                    }
                }.show()
        }
    }
    override fun onDestroy(){pending=null;scope.cancel();super.onDestroy()}
}
