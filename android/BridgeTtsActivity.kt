package com.phlox.tvwebbrowser.activity.main

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** D-pad accessible audition UI. No global Android voice settings changed. */
class BridgeTtsActivity : BridgeLocalActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var speech: BridgeTts
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private lateinit var settings: TextView
    private lateinit var readingModeButton: Button
    private lateinit var network: CheckBox
    private lateinit var rateSlider: SeekBar
    private lateinit var pitchSlider: SeekBar
    private lateinit var rateValue: TextView
    private lateinit var pitchValue: TextView
    private var language = "pl"
    private var cloudOnly=false
    private val chirp by lazy { BridgeChirp(this) }
    private var offset = 0
    private var rate = 100
    private var pitch = 100
    private var selected: String? = null
    private var busy = false
    private var taskJob: Job? = null
    private var refreshGeneration = 0
    private var notice = ""
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if(com.phlox.tvwebbrowser.AppContext.kidsProfile){finish();return}
        speech=BridgeTts(this)
        val panel=LinearLayout(this).apply {orientation=LinearLayout.VERTICAL;setPadding(48,32,48,32)}
        val scroll=ScrollView(this).apply {addView(panel,ViewGroup.LayoutParams(-1,-2))}
        panel.addView(TextView(this).apply {text="TV Bridge — Lektor";textSize=24f})
        panel.addView(TextView(this).apply {text="Głosy Androida lub Google Chirp 3 HD. Wybierz głos, odsłuchaj i zapisz."})
        settings=TextView(this);panel.addView(settings)
        readingModeButton=Button(this).apply {
            setOnClickListener {
                if(!busy) {
                    val modes = arrayOf("saved","auto","pl","en")
                    val labels = arrayOf("Domyślny zapisany głos","Automatycznie według języka strony","Polski","English")
                    android.app.AlertDialog.Builder(this@BridgeTtsActivity)
                        .setTitle("Język odczytu stron")
                        .setSingleChoiceItems(labels,modes.indexOf(speech.readingMode())) { dialog,i ->
                            runCatching { speech.setReadingMode(modes[i]) }
                                .onSuccess { notice="Zapisano język odczytu: "+labels[i] }
                                .onFailure { notice="Nie udało się zapisać języka odczytu." }
                            updateSettings()
                            dialog.dismiss()
                        }.setNegativeButton("Anuluj",null).show()
                }
            }
        }
        panel.addView(readingModeButton)
        network=CheckBox(this).apply {text="Zezwól na głosy internetowe";isChecked=false};panel.addView(network)
        fun button(label:String,action:()->Unit){panel.addView(Button(this).apply{text=label;setOnClickListener{action()}})}
        button("Polski — głosy Androida"){if(!busy){speech.stop();cloudOnly=false;language="pl";offset=0;loadPreferences();refresh()}}
        button("English"){if(!busy){speech.stop();cloudOnly=false;language="en";offset=0;loadPreferences();refresh()}}
        button("Google Chirp 3 HD — 30 polskich głosów"){if(!busy){speech.stop();cloudOnly=true;language="pl";offset=0;loadPreferences();refresh()}}
        button("Chirp 3 HD — wybierz klucz z sejfu"){configureChirp()}
        button("Chirp 3 HD — wyłącz dostęp"){if(!busy){speech.stop();chirp.unbind();network.isChecked=false;notice="Wyłączono dostęp Google";refresh()}}
        panel.addView(TextView(this).apply{text="Użyj strzałek lewo/prawo na pilocie, aby zmienić wartość o 10 punktów procentowych."})
        fun scale(title:String, change:(Int)->Unit): Pair<TextView,SeekBar> {
            val value=TextView(this).apply{textSize=18f};panel.addView(value)
            val slider=SeekBar(this).apply{
                max=150;progress=50;keyProgressIncrement=10;isFocusable=true;contentDescription=title
                setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar:SeekBar?,progress:Int,fromUser:Boolean){change(progress+50)}
                    override fun onStartTrackingTouch(bar:SeekBar?){}
                    override fun onStopTrackingTouch(bar:SeekBar?){}
                })
            }
            panel.addView(slider,LinearLayout.LayoutParams(-1,-2))
            val marks=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
            for((index,label) in listOf("50%","100%","150%","200%").withIndex()){
                marks.addView(TextView(this).apply{
                    text=label;gravity=if(index==0)android.view.Gravity.START else if(index==3)android.view.Gravity.END else android.view.Gravity.CENTER
                },LinearLayout.LayoutParams(0,-2,if(index==0||index==3)0.5f else 1f))
            }
            panel.addView(marks)
            return value to slider
        }
        val tempo=scale("Tempo"){rate=it;updateSettings()}
        rateValue=tempo.first;rateSlider=tempo.second
        val tone=scale("Ton"){pitch=it;updateSettings()}
        pitchValue=tone.first;pitchSlider=tone.second
        button("Odsłuchaj ponownie"){audition()}
        button("Zatrzymaj"){if(!busy)speech.stop()}
        button("Zapisz głos, tempo i ton"){
            val name=selected
            if(name==null) notice="Najpierw wybierz głos."
            else runTask{
                speech.select(language,name,rate,pitch,network.isChecked)
                loadPreferences()
                updateSavedLabels()
                notice="Zapisano i zweryfikowano głos "+name
            }
        }
        button("Usuń zapamiętany wybór"){runTask{speech.reset(language);loadPreferences();updateSavedLabels();notice="Usunięto preferencje głosu"}}
        button("Odśwież głosy"){if(!busy){offset=0;refresh()}}
        status=TextView(this);panel.addView(status)
        list=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL};panel.addView(list)
        setContentView(scroll)
        language=speech.preferredLanguage();cloudOnly=BridgeChirp.isVoice(speech.preferences(language).voice);loadPreferences();refresh()
        scope.launch {
            while(true){
                val s=speech.status()
                status.text=notice+"\n"+s.optString("state")+
                    (if(s.isNull("error")) "" else ": "+s.optString("error"))+
                    (if(s.isNull("start_ms")) "" else " · start "+s.optLong("start_ms")+" ms")+
                    (if(s.isNull("done_ms")) "" else " · koniec "+s.optLong("done_ms")+" ms")+
                    (if(s.isNull("fallback_reason")) "" else " · lokalny fallback: "+s.optString("fallback_reason"))
                delay(400)
            }
        }
    }
    private fun loadPreferences(){
        val saved=speech.preferences(language)
        selected=saved.voice;rate=saved.rate;pitch=saved.pitch;network.isChecked=saved.network
        rateSlider.progress=rate-50;pitchSlider.progress=pitch-50;updateSettings()
    }
    private fun updateSettings(){
        val saved=speech.preferences(language)
        settings.text=(if(language=="pl")"Polski" else "English")+" · Wybrany: "+(selected?:"—")+
            "\nZapisany: "+(saved.voice?:"—")+
            "\nZapisane tempo: "+saved.rate+"% · Internet: "+(if(saved.network)"tak" else "nie")
        if(::readingModeButton.isInitialized) readingModeButton.text="Język odczytu: "+when(speech.readingMode()){
            "auto" -> "Automatycznie"
            "pl" -> "Polski"
            "en" -> "English"
            else -> "Domyślny zapisany głos ("+speech.preferredLanguage()+")"
        }
        if(::rateValue.isInitialized) rateValue.text="Tempo: "+rate+"%"+(if(rate==100)" (normalne)" else "")
        val google=BridgeChirp.isVoice(selected)
        if(::pitchSlider.isInitialized)pitchSlider.isEnabled=!google
        if(::pitchValue.isInitialized) pitchValue.text=if(google)"Ton: naturalny (Chirp 3 HD)" else "Ton: "+pitch+"%"+(if(pitch==100)" (normalny)" else "")
    }
    private fun updateSavedLabels(){
        if(!::list.isInitialized)return
        val saved=speech.preferences(language).voice
        for(i in 0 until list.childCount){
            val button=list.getChildAt(i) as? Button ?: continue
            val name=button.tag as? String ?: continue
            val base=button.text.toString().removeSuffix(" · zapisany")
            button.text=base+(if(name==saved)" · zapisany" else "")
        }
    }
    private fun runTask(task:suspend ()->Unit){
        if(busy||isFinishing)return
        busy=true
        taskJob=scope.launch{
            try{task()}catch(e:CancellationException){throw e}
            catch(e:Exception){notice="Niepowodzenie: "+(e.message?:"tts_error").take(120)
                android.widget.Toast.makeText(this@BridgeTtsActivity,notice,android.widget.Toast.LENGTH_LONG).show()}
            finally{busy=false}
        }
    }
    private fun audition(){
        val name=selected?:return
        runTask{notice="Odsłuch: "+name;speech.audition(language,name,rate,pitch,network.isChecked)}
    }
    private fun configureChirp(){
        runTask{
            val rows=BridgeVault(this).list()
            val items=(0 until rows.length()).map{rows.getJSONObject(it)}.filter{
                it.getString("kind")=="api_key" && it.getString("origin")==BridgeChirp.ORIGIN}
            if(items.isEmpty()){notice="Dodaj w sejfie klucz API dla "+BridgeChirp.ORIGIN;return@runTask}
            android.app.AlertDialog.Builder(this)
                .setTitle("Wybierz klucz Google. Tekst czytanych stron będzie wysyłany do Google.")
                .setItems(items.map{it.getString("name")}.toTypedArray()){_,i->
                    runTask{
                        val row=items[i];chirp.bind(row.getString("id"),row.getInt("revision"))
                        network.isChecked=true;notice="Połączono klucz z lektorem. Wybierz głos i zapisz."
                    }
                }.setNegativeButton("Anuluj",null).show()
        }
    }
    private fun refresh(){
        val generation=++refreshGeneration
        runTask{
            if(cloudOnly){
                list.removeAllViews()
                val budget=chirp.usage()
                list.addView(TextView(this).apply{
                    text="Google Chirp 3 HD · "+(if(chirp.configured())"klucz skonfigurowany" else "brak klucza")+
                        " · zarezerwowane: "+budget.used+" / "+BridgeChirp.LIMIT+" bajtów UTF-8 ("+budget.month+")"
                })
                for((label,names) in listOf("Żeńskie" to BridgeChirp.female,"Męskie" to BridgeChirp.male)){
                    list.addView(TextView(this).apply{text=label;textSize=20f})
                    for(name in names){
                        val voice="pl-PL-Chirp3-HD-"+name
                        list.addView(Button(this).apply{
                            tag=voice
                            text=name+(if(speech.preferences(language).voice==voice)" · zapisany" else "")
                            setOnClickListener{if(!busy){selected=voice;pitch=100;pitchSlider.progress=50;updateSettings()
                                if(network.isChecked&&chirp.configured())audition()
                                else notice="Wybierz klucz i zezwól na głosy internetowe."}}
                        })
                    }
                }
                notice="Chirp: wybierz głos, odsłuchaj i zapisz. Ton regulowany tylko w silniku Androida."
                return@runTask
            }
            val data=speech.list(language,offset,10)
            if(generation!=refreshGeneration||isFinishing)return@runTask
            list.removeAllViews()
            list.addView(TextView(this).apply{text="Silnik domyślny: "+data.optString("default_engine")+" · głosów: "+data.optInt("android_total")})
            val rows=data.getJSONArray("voices")
            for(i in 0 until rows.length()){
                val v=rows.getJSONObject(i)
                if(v.optString("provider")=="google_chirp3")continue
                list.addView(Button(this).apply{
                    tag=v.getString("voice")
                    text=v.getString("voice")+" · "+v.getString("locale")+
                        (if(v.getBoolean("network"))" · internet" else " · lokalny")+
                        (if(v.getBoolean("missing_data"))" · brak danych" else "")+
                        " · jakość "+v.getInt("quality")+" / opóźnienie "+v.getInt("latency")+
                        (if(v.getBoolean("preferred"))" · zapisany" else "")
                    setOnClickListener{if(!busy){selected=v.getString("voice");updateSettings();audition()}}
                })
            }
            if(offset>0)list.addView(Button(this).apply{text="Poprzednia strona";setOnClickListener{if(!busy){offset=(offset-10).coerceAtLeast(0);refresh()}}})
            if(offset+10<data.optInt("android_total"))list.addView(Button(this).apply{text="Następna strona";setOnClickListener{if(!busy){offset+=10;refresh()}}})
            notice="Wybierz głos, aby go odsłuchać."
        }
    }
    override fun onPause(){taskJob?.cancel();if(::speech.isInitialized)speech.close();super.onPause()}
    override fun onDestroy(){scope.cancel();if(::speech.isInitialized)speech.close();super.onDestroy()}
}
