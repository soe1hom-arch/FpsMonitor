package com.FpsMonitor;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public class SettingsActivity extends Activity {
    private final int bg=Color.rgb(8,15,27), surface=Color.rgb(17,28,44), mint=Color.rgb(102,232,194), white=Color.rgb(238,245,250), muted=Color.rgb(151,169,188);
    private android.content.SharedPreferences prefs;
    private TextView sizeValue;
    @Override public void onCreate(Bundle b){super.onCreate(b); getWindow().setStatusBarColor(bg);getWindow().setNavigationBarColor(bg);prefs=getSharedPreferences("fpsmonitor",MODE_PRIVATE);
        ScrollView sc=new ScrollView(this);sc.setBackgroundColor(bg);LinearLayout page=new LinearLayout(this);page.setOrientation(1);page.setPadding(dp(20),dp(22),dp(20),dp(30));sc.addView(page);setContentView(sc);
        page.addView(label("HUD SETTINGS",24,white,true));page.addView(label("Atur informasi dan ukuran floating panel",12,muted,false));space(page,20);
        LinearLayout card=card();page.addView(card);
        toggle(card,"Game FPS","hud_fps",true);toggle(card,"CPU usage","hud_cpu",true);toggle(card,"GPU utilization","hud_gpu",true);toggle(card,"RAM usage","hud_ram",true);toggle(card,"Battery level","hud_battery",true);toggle(card,"Thermal sensor","hud_thermal",false);toggle(card,"Screen refresh rate","hud_hz",true);toggle(card,"Telemetry status text","hud_status",false);toggle(card,"CPU frequency","hud_cpu_freq",false);toggle(card,"GPU clock","hud_gpu_freq",false);toggle(card,"GPU type","hud_gpu_vendor",false);toggle(card,"Display measured FPS (not game FPS)","hud_display_fps",false);toggle(card,"Per-core CPU load","hud_cores",false);
        space(page,18);LinearLayout size=card();page.addView(size);size.addView(label("FLOATING PANEL WIDTH",12,mint,true));sizeValue=label("252 dp",20,white,true);size.addView(sizeValue);SeekBar seek=new SeekBar(this);seek.setMax(220);int initial=prefs.getInt("hud_width",252);seek.setProgress(Math.max(0,Math.min(220,initial-180)));seek.setProgressTintList(android.content.res.ColorStateList.valueOf(mint));seek.setThumbTintList(android.content.res.ColorStateList.valueOf(mint));size.addView(seek);updateSize(initial);seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}public void onProgressChanged(SeekBar b,int v,boolean u){int w=180+v;updateSize(w);prefs.edit().putInt("hud_width",w).apply();}});
        space(page,8);page.addView(label("Ukuran dapat diubah antara 180–400 dp. Pengaturan diterapkan langsung jika HUD sedang aktif.",11,muted,false));space(page,20);
        TextView apply=button("APPLY HUD SETTINGS",mint,bg);page.addView(apply);apply.setOnClickListener(v->{if(isOverlayRunning()){Intent i=new Intent(this,OverlayService.class).setAction(OverlayService.ACTION_REFRESH_SETTINGS);startService(i);}finish();});
        space(page,10);TextView back=button("BACK TO DASHBOARD",surface,white);page.addView(back);back.setOnClickListener(v->finish());
    }
    private boolean isOverlayRunning(){ActivityManager am=(ActivityManager)getSystemService(ACTIVITY_SERVICE);if(am==null)return false;for(ActivityManager.RunningServiceInfo info:am.getRunningServices(Integer.MAX_VALUE)){if(OverlayService.class.getName().equals(info.service.getClassName()))return true;}return false;}
    private void toggle(LinearLayout c,String title,String key,boolean def){LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(0,dp(7),0,dp(7));TextView t=label(title,14,white,true);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));android.widget.Switch sw=new android.widget.Switch(this);sw.setTextColor(white);sw.setButtonTintList(android.content.res.ColorStateList.valueOf(mint));sw.setChecked(prefs.getBoolean(key,def));sw.setOnCheckedChangeListener((b,on)->prefs.edit().putBoolean(key,on).apply());r.addView(sw);c.addView(r);}
    private void updateSize(int w){if(sizeValue!=null)sizeValue.setText(w+" dp");}
    private LinearLayout card(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(dp(16),dp(12),dp(16),dp(12));GradientDrawable d=new GradientDrawable();d.setColor(surface);d.setCornerRadius(dp(18));d.setStroke(dp(1),0x3345CDAF);l.setBackground(d);return l;}
    private TextView label(String s,int z,int c,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(z);t.setTextColor(c);t.setTypeface(Typeface.create("sans-serif",bold?1:0));return t;}
    private TextView button(String s,int c,int fg){TextView t=label(s,12,fg,true);t.setGravity(Gravity.CENTER);t.setPadding(dp(12),dp(15),dp(12),dp(15));GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(14));t.setBackground(d);return t;}
    private void space(LinearLayout p,int h){View v=new View(this);p.addView(v,new LinearLayout.LayoutParams(1,dp(h)));}private int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
}
