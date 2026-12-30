package com.demo.singletest.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.demo.singletest.App
import java.lang.reflect.Field


/**
 * @author lsh
 * @date 2025/1/24 16:11
 */
object Utils {
    fun tel(context: Context, num: String) {
        val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$num"))
        context.startActivity(intent)
    }

    fun toTel(context: Context, num: String) {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$num"))
        context.startActivity(intent)
    }

    fun getResStrings(): String {
        val stringClass = Class.forName(App.context.packageName + ".R\$string")
        val fields = stringClass.getDeclaredFields()
        val builder = StringBuilder()
        for (field in fields) {
            // 跳过内部字段
            if (field.isSynthetic()) {
                continue
            }
            field.setAccessible(true)
            // 获取资源ID
            val resId = field.getInt(null)
            // 获取字段名（如app_name）
            val name = field.getName()
            val value = App.context.resources.getString(resId)
            builder.append("ResStrings[$resId-$name] $value\n")
            L.d("getResStrings[$resId-$name] $value")
        }
        return builder.toString()
    }

    fun getAssetsResourceIds(context: Context): MutableList<Int?> {
        val resourceIds: MutableList<Int?> = ArrayList<Int?>()
        try {
            val res = context.getResources()
            val resClass: Class<*> = res.javaClass
            val field: Field = resClass.getDeclaredField("mAssets")
            field.setAccessible(true)
            val assetManager: Any = field.get(res)
            val assetManagerClass: Class<*> = assetManager.javaClass
            val getResTable = assetManagerClass.getDeclaredMethod("getResTable")
            getResTable.setAccessible(true)
            val resTable = getResTable.invoke(assetManager)
            val resTableClass: Class<*> = resTable!!.javaClass
            val pkgField: Field = resTableClass.getDeclaredField("mPkgs")
            pkgField.setAccessible(true)
            val pkgs = pkgField.get(resTable) as Array<Any?>
            for (pkg in pkgs) {
                if (pkg != null) {
                    val typeStringsField: Field = pkg.javaClass.getDeclaredField("mTypeStrings")
                    typeStringsField.setAccessible(true)
                    val typeStrings = typeStringsField.get(pkg) as Array<Any?>
                    for (i in typeStrings.indices) {
                        if (typeStrings[i] != null && typeStrings[i].toString() == "string") {
                            val entryStringsField: Field =
                                pkg.javaClass.getDeclaredField("mEntryStrings")
                            entryStringsField.setAccessible(true)
                            val entryStrings = entryStringsField.get(pkg) as Array<Any?>
                            val entryFlagsField: Field =
                                pkg.javaClass.getDeclaredField("mEntryFlags")
                            entryFlagsField.setAccessible(true)
                            val entryFlags = entryFlagsField.get(pkg) as IntArray
                            for (j in entryStrings.indices) {
                                if ((entryFlags[j] and 0x00000001) == 0) { // 非系统资源
                                    resourceIds.add(i * 0x10000 + j)
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return resourceIds
    }

    fun toast(msg: String){
        Toast.makeText(App.context,msg, Toast.LENGTH_SHORT).show()
    }
}