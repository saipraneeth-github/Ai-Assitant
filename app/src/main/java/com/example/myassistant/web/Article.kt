package com.example.myassistant.web

/** A fetched and extracted article (T-053). [text] is plain text with no HTML markup. */
data class Article(val url: String, val title: String, val text: String)
