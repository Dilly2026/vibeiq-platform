package com.vibeiq.main

import android.widget.EditText

// Bridge for source that uses the JVM-style property name.
var EditText.singleLine: Boolean
    get() = isSingleLine
    set(value) { isSingleLine = value }
