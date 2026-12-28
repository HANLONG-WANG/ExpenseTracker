package com.yohaku.expensetracker

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import kotlin.math.roundToInt

/** Debug-only host. Use activity resources so that Compose dialogs inherit the same metrics. */
class TravelTestActivity:ComponentActivity(){
    companion object { var width:Int?=null }
    override fun attachBaseContext(newBase:Context){
        val dp=width
        if(dp==null){super.attachBaseContext(newBase);return}
        val metrics=newBase.resources.displayMetrics
        val overrides=Configuration().apply{
            densityDpi=(metrics.widthPixels*160f/dp).roundToInt()
            screenWidthDp=dp
            smallestScreenWidthDp=dp
            screenHeightDp=(metrics.heightPixels*160f/densityDpi).roundToInt()
            fontScale=if(dp==320)1.3f else 1f
        }
        super.attachBaseContext(newBase.createConfigurationContext(overrides))
    }
}
