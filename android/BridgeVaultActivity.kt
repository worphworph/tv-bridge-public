package com.phlox.tvwebbrowser.activity.main

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Local-only management. Secrets are never copied automatically or returned to the relay. */
class BridgeVaultActivity : BridgeLocalActivity() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    private val handler=Handler(Looper.getMainLooper())
    private lateinit var vault:BridgeVault
    private lateinit var rows:LinearLayout
    private var dialog:AlertDialog?=null
    private var task:Job?=null
    private var active=false
    private var generation=0
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        if(com.phlox.tvwebbrowser.AppContext.kidsProfile){finish();return}
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        vault=BridgeVault(this)
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(48,32,48,32)}
        panel.addView(TextView(this).apply{text="TV Bridge — Sejf";textSize=24f})
        panel.addView(TextView(this).apply{text="Lokalny magazyn zaszyfrowany przez Android Keystore. Wypełnienie wymaga zgodnego adresu HTTPS. Dla wybranego wpisu możesz jednorazowo zezwolić AI na automatyczne wypełnianie bez pilota. Klucze API pozostają dostępne tylko lokalnie. Dostęp do odblokowanego urządzenia nie jest dodatkowo chroniony PIN-em sejfu. Odinstalowanie aplikacji może oznaczać utratę zapisów."})
        panel.addView(Button(this).apply{text="Dodaj pozycję";setOnClickListener{if(active)edit(null)}})
        panel.addView(Button(this).apply{text="Odśwież";setOnClickListener{refresh()}})
        rows=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        panel.addView(rows)
        setContentView(ScrollView(this).apply{addView(panel)})
    }
    override fun onResume(){super.onResume();active=true;if(::vault.isInitialized)refresh()}
    override fun onPause(){
        active=false;generation++;task?.cancel();dialog?.dismiss();dialog=null
        handler.removeCallbacksAndMessages(null)
        super.onPause()
    }
    override fun onDestroy(){scope.cancel();handler.removeCallbacksAndMessages(null);super.onDestroy()}
    private fun message(text:String){Toast.makeText(this,text,Toast.LENGTH_LONG).show()}
    private fun refresh(){
        if(!active||!::rows.isInitialized)return
        val request=++generation
        scope.launch{
            try{
                val entries=vault.list()
                if(!active||request!=generation)return@launch
                rows.removeAllViews()
                if(entries.length()==0)rows.addView(TextView(this@BridgeVaultActivity).apply{text="Brak zapisów"})
                for(i in 0 until entries.length()){
                    val row=entries.getJSONObject(i)
                    rows.addView(Button(this@BridgeVaultActivity).apply{
                        text=row.getString("name")+" · "+row.getString("origin")
                        setOnClickListener{if(active)edit(row)}
                    })
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){message("Nie można odczytać sejfu. Nie usuwaj danych aplikacji.")}
        }
    }
    private fun secureShow(d:AlertDialog){
        dialog?.dismiss()
        dialog=d
        d.setOnDismissListener{if(dialog===d)dialog=null}
        d.show()
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    private fun edit(row:JSONObject?){
        val panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,8,24,8)}
        val id=row?.getString("id");val revision=row?.getInt("revision")
        val name=EditText(this).apply{hint="Nazwa usługi";setSingleLine(true);setText(row?.getString("name").orEmpty());isSaveEnabled=false}
        val site=EditText(this).apply{hint="https://example.com";setSingleLine(true);inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI;setText(row?.getString("origin").orEmpty());isSaveEnabled=false}
        val kind=android.widget.CheckBox(this).apply{text="Hasło (odznacz dla klucza API)";isChecked=row?.optString("kind")=="password"}
        val username=EditText(this).apply{
            hint="Login / e-mail (opcjonalny)";setSingleLine(true);setText(row?.optString("username").orEmpty())
            isSaveEnabled=false;imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        val secret=EditText(this).apply{
            hint=if(row==null)"Wartość" else "Nowa wartość (puste = bez zmian)"
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true);isSaveEnabled=false;imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            if(android.os.Build.VERSION.SDK_INT>=26)importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val autoFill=android.widget.CheckBox(this).apply{
            text="Zezwól AI na wypełnianie tego wpisu na wskazanej witrynie bez ponownego potwierdzenia"
            isChecked=row?.optBoolean("allow_ai_fill",false)==true
        }
        site.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){autoFill.isChecked=false}
            override fun afterTextChanged(s:android.text.Editable?){}
        })
        panel.addView(name);panel.addView(site);panel.addView(kind);panel.addView(username);panel.addView(secret);panel.addView(autoFill)
        username.isEnabled=kind.isChecked
        kind.setOnCheckedChangeListener{_,checked->username.isEnabled=checked;autoFill.isChecked=false}
        val d=AlertDialog.Builder(this).setTitle(if(row==null)"Dodaj wpis" else "Edytuj wpis")
            .setView(ScrollView(this).apply{addView(panel)})
            .setNegativeButton("Anuluj",null).setPositiveButton("Zapisz",null).create()
        if(row!=null){
            panel.addView(Button(this).apply{
                text="Pokaż zapisany klucz lub hasło"
                setOnClickListener{d.dismiss();confirmReveal(row)}
            })
            panel.addView(Button(this).apply{
                text="Usuń wpis"
                setOnClickListener{
                    d.dismiss()
                    val confirm=AlertDialog.Builder(this@BridgeVaultActivity).setMessage("Usunąć ten wpis bez możliwości odzyskania?")
                        .setNegativeButton("Anuluj",null).setPositiveButton("Usuń"){_,_->
                            task=scope.launch{
                                try{vault.delete(requireNotNull(id),requireNotNull(revision));refresh()}
                                catch(e:CancellationException){throw e}
                                catch(_:Exception){message("Nie udało się usunąć wpisu")}
                            }
                        }.create()
                    secureShow(confirm)
                }
            })
        }
        secureShow(d)
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val n=name.text.toString().trim();val target=site.text.toString().trim()
            val type=if(kind.isChecked)"password" else "api_key"
            val value=secret.text.toString().takeIf{it.isNotEmpty()}
            d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=false
            task=scope.launch{
                try{vault.save(n,target,type,value,id,revision,if(type=="password")username.text.toString() else "",allowAiFill=autoFill.isChecked);secret.text.clear();d.dismiss();refresh()}
                catch(e:CancellationException){throw e}
                catch(_:Exception){if(active){message("Nie zapisano. Sprawdź nazwę, adres HTTPS i wartość.");d.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=true}}
            }
        }
    }
    private fun confirmReveal(row:JSONObject){
        val confirm=AlertDialog.Builder(this).setTitle("Pokaż wartość na telewizorze?")
            .setMessage("Upewnij się, że nikt nie widzi ekranu. Wartość zniknie po 15 sekundach.")
            .setNegativeButton("Anuluj",null).setPositiveButton("Pokaż"){_,_->
                task=scope.launch{
                    try{
                        val value=vault.localReveal(row.getString("id"),row.getInt("revision"))
                        if(!active)return@launch
                        val view=TextView(this@BridgeVaultActivity).apply{text=value;setPadding(32,24,32,24);setTextIsSelectable(false);isSaveEnabled=false}
                        val reveal=AlertDialog.Builder(this@BridgeVaultActivity).setTitle(row.getString("name"))
                            .setView(view).setPositiveButton("Ukryj",null).create()
                        secureShow(reveal)
                        reveal.setOnDismissListener{view.text="";if(dialog===reveal)dialog=null}
                        handler.postDelayed({if(dialog===reveal)reveal.dismiss()},15000L)
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){message("Nie udało się odczytać wartości")}
                }
            }.create()
        secureShow(confirm)
    }
}
