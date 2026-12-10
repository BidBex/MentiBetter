package com.answerai.overlay

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Overlay content is hosted in a Service, so use the plain collectAsState (no Activity lifecycle needed). */
@Composable
fun <T> StateFlow<T>.collectAsStateCompat(): State<T> = collectAsState()

@Composable
fun <T> Flow<T>.collectAsStateCompat(initial: T): State<T> = collectAsState(initial)
