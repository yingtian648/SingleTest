package com.demo.singletest;

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * @author lsh
 * @date 2025/12/18 15:44
 * @description
 */
public class Test {

    @SuppressLint({"PrivateApi", "BlockedPrivateApi", "SoonBlockedPrivateApi"})
    public static List<Locale> loadSystemLocalesViaReflection(Context context) throws Exception {
         Class<?> picker = Class.forName("com.android.internal.app.LocalePicker");
         Method getAll = picker.getDeclaredMethod("getAllAssetLocales", Context.class, boolean.class);
        // 第二个参数为是否开发者模式；一般传 false 即可
        List<?> infos = (List<?>) getAll.invoke(null, context, false);

        @SuppressLint("PrivateApi") Class<?> infoCls = Class.forName("com.android.internal.app.LocalePicker$LocaleInfo");
         Method getLocale = infoCls.getDeclaredMethod("getLocale");

        List<Locale> locales = new ArrayList<>(infos.size());
        if (infos.isEmpty()) {
            return locales;
        }
        for (Object info : infos) {
            locales.add((Locale) getLocale.invoke(info));
        }
        return locales;
    }

}
