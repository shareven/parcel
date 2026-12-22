package com.xxxx.parcel.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri

fun openTaobaoIdentityEntry(context: Context) {
    val pkg = "com.taobao.taobao"
    val lastmile =
        "https://pages-fast.m.taobao.com/wow/z/uniapp/1100333/last-mile-fe/m-end-school-tab/home"
    val candidates = listOf(
        "tbopen://m.taobao.com/tbopen/index.html?h5Url=" + Uri.encode(lastmile),
    )
    for (u in candidates) {
        try {
            val i = Intent(Intent.ACTION_VIEW, u.toUri())
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
            return
        } catch (_: Exception) {
        }
    }
    try {
        val i = Intent(Intent.ACTION_VIEW, lastmile.toUri())
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        i.setClassName(pkg, "com.taobao.browser.BrowserActivity")
        context.startActivity(i)
        return
    } catch (_: Exception) {
    }
}

// 用 scheme 直达第三方 App 的指定页面；限定包名避免被其他应用抢注，未安装或无法解析时退回启动页
private fun openThirdPartyPage(context: Context, pkg: String, uri: String) {
    try {
        val i = Intent(Intent.ACTION_VIEW, uri.toUri()).setPackage(pkg)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
        return
    } catch (_: Exception) {
    }
    try {
        val i = context.packageManager.getLaunchIntentForPackage(pkg)
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
        }
    } catch (_: Exception) {
    }
}

// 淘宝「我的订单」原生页；taobao://taobao.com/orders/1 实测会落到购物车，tm.m.taobao.com 才是订单列表
fun openTaobaoOrderList(context: Context) =
    openThirdPartyPage(context, "com.taobao.taobao", "taobao://tm.m.taobao.com/list.htm")

// 京东订单列表，params 为 JSON 需整体 URL 编码
fun openJdOrderList(context: Context) =
    openThirdPartyPage(
        context, "com.jingdong.app.mall",
        Uri.Builder().scheme("openapp.jdmobile").authority("virtual")
            .appendQueryParameter("params", """{"category":"jump","des":"orderlist"}""")
            .build().toString()
    )

// 拼多多「我的订单」
fun openPddOrderList(context: Context) =
    openThirdPartyPage(context, "com.xunmeng.pinduoduo", "pinduoduo://com.xunmeng.pinduoduo/orders.html")

// 抖音「全部订单」
fun openDouyinOrderList(context: Context) =
    openThirdPartyPage(context, "com.ss.android.ugc.aweme", "snssdk1128://ecom_order_list")

// 闲鱼「我买到的」；host 区分大小写，写成小写会落到「最新版本」兜底页
fun openXianyuOrderList(context: Context) =
    openThirdPartyPage(context, "com.taobao.idlefish", "fleamarket://BoughtItems")

fun openPddIdentityEntry(context: Context) {
    val pkg = "com.xunmeng.pinduoduo"
    val schemes = listOf(
        "pinduoduo://com.xunmeng.pinduoduo/mdkd/package",
        "pinduoduo://com.xunmeng.pinduoduo/",
        "pinduoduo://"
    )
    for (u in schemes) {
        try {
            val i = Intent(Intent.ACTION_VIEW, u.toUri())
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
            return
        } catch (_: Exception) {
        }
    }
    try {
        val i = context.packageManager.getLaunchIntentForPackage(pkg)
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
            return
        }
    } catch (_: Exception) {
    }
}

// 身份码页通用跳转：逐个尝试限定包名的 scheme（避免被其他应用抢注），都失败则拉起目标 App 首页，再退回网页版
private fun openIdentityPage(context: Context, pkg: String, uris: List<String>, webUrl: String? = null) {
    for (u in uris) {
        try {
            val i = Intent(Intent.ACTION_VIEW, u.toUri()).setPackage(pkg)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
            return
        } catch (_: Exception) {
        }
    }
    try {
        val i = context.packageManager.getLaunchIntentForPackage(pkg)
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
            return
        }
    } catch (_: Exception) {
    }
    if (webUrl == null) return
    try {
        val i = Intent(Intent.ACTION_VIEW, webUrl.toUri())
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
    } catch (_: Exception) {
    }
}

// 京东「身份码」是 H5 页（convenient-h5.jd.com/identityCode），通过 openApp 协议 des=m 在京东 App 内打开；实测 openapp.jdmobile / openjd 均可
fun openJdIdentityEntry(context: Context) {
    val h5 = "https://convenient-h5.jd.com/identityCode"
    val params = """{"category":"jump","des":"m","url":"$h5"}"""
    openIdentityPage(
        context, "com.jingdong.app.mall",
        listOf(
            Uri.Builder().scheme("openapp.jdmobile").authority("virtual")
                .appendQueryParameter("params", params).build().toString(),
            Uri.Builder().scheme("openjd").authority("virtual")
                .appendQueryParameter("params", params).build().toString(),
        ),
        h5
    )
}

// 菜鸟裹裹「身份码」（驿站取件码）
fun openCainiaoIdentityEntry(context: Context) =
    openIdentityPage(
        context, "com.cainiao.wireless",
        listOf("cainiao://desktop/station_code"),
        "https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html?bizEntry=ALIPAY_GUOGUO"
    )
