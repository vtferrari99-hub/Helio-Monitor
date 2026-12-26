package com.coffeelabs.monitor.util

import android.content.Context

/** getSystemService tipado e não-nulo (os serviços usados existem em todo Android 10+). */
inline fun <reified T : Any> Context.sys(): T = getSystemService(T::class.java) as T
