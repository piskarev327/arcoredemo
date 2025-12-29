package com.example.arcoredemo

import java.io.Serializable

data class ModelGroup(
    val name: String,
    val models: List<String>
) : Serializable