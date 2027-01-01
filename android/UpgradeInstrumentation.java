package org.tvbridge.releasecheck;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;

public final class UpgradeInstrumentation extends Instrumentation {
  private Bundle args;
  @Override public void onCreate(Bundle arguments) {
    super.onCreate(arguments);
    args=arguments;
    start();
  }
  private static void check(boolean ok, String name) {
    if (!ok) throw new AssertionError(name);
  }
  @Override public void onStart() {
    Bundle result = new Bundle();
    try {
      Context c = getTargetContext();
      String pkg = "org.tvbridge.browser.gecko.dev";
      check(pkg.equals(c.getPackageName()), "package");
      check((c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE)==0, "production is debuggable");
      check(c.getPackageManager().getPackageInfo(pkg, 0).getLongVersionCode()==162, "version code");
      check("3.2.0-tvbridge.65".equals(c.getPackageManager().getPackageInfo(pkg, 0).versionName), "version name");
      check("preserved_v85".equals(c.getSharedPreferences("tvbridge_release_smoke",0).getString("marker","")), "V85 shared preferences");
      check(c.getSharedPreferences("tv_bridge_audio_v1",0).getBoolean("muted",false), "V85 mute");
      check("v85-user-data".equals(new String(Files.readAllBytes(new File(c.getFilesDir(),"release_smoke_marker").toPath()),StandardCharsets.UTF_8)), "V85 files");
      SharedPreferences p=c.getSharedPreferences("tv_bridge_engine_v1",0);
      String expected=args.getString("expectedEngine","gecko");
      check(expected.equals(p.getString("engine","gecko")), "engine preference");
      ClassLoader cl=c.getClassLoader();
      check(Class.forName("com.phlox.tvwebbrowser.webengine.gecko.GeckoWebEngine",false,cl)!=null,"Gecko reflection");
      check(Class.forName("com.phlox.tvwebbrowser.webengine.webview.WebViewWebEngine",false,cl)!=null,"Chromium reflection");
      Class<?> nativeClass=Class.forName("com.phlox.tvwebbrowser.browser.adblock.BridgeRustNative",true,cl);
      Method clear=nativeClass.getDeclaredMethod("nativeClear");
      clear.setAccessible(true);
      check(Boolean.TRUE.equals(clear.invoke(null)), "actual Rust JNI native call");
      Intent launch=c.getPackageManager().getLaunchIntentForPackage(pkg);
      check(launch!=null,"launch intent");
      launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      Activity a=startActivitySync(launch);
      long deadline=SystemClock.elapsedRealtime()+15000;
      while(SystemClock.elapsedRealtime()<deadline&&!a.hasWindowFocus()) Thread.sleep(100);
      check(!a.isFinishing()&&a.getWindow().getDecorView().isShown(),"activity live and visible");
      runOnMainSync(a::finish);
      waitForIdleSync();
      check(p.edit().putString("engine","gecko".equals(expected)?"chromium":"gecko").commit(),"save next engine");
      result.putString("stream","SMOKE_PASS engine="+expected+" package="+pkg+" data/mute preserved; production non-debuggable; JNI OK\n");
      finish(Activity.RESULT_OK,result);
    } catch(Throwable t) {
      result.putString("stream","SMOKE_FAIL "+Log.getStackTraceString(t));
      finish(Activity.RESULT_CANCELED,result);
    }
  }
}
