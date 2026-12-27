/*
 * Copyright 2024 Readium Foundation. All rights reserved.
 * Use of this source code is governed by the BSD-style license
 * available in the top-level LICENSE file of the project.
 */

@file:OptIn(ExperimentalReadiumApi::class)

package org.readium.navigator.web.reflowable.resource

import android.annotation.SuppressLint
import android.view.ActionMode
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.readium.navigator.common.DecorationChange
import org.readium.navigator.common.DecorationListener
import org.readium.navigator.common.TapEvent
import org.readium.navigator.common.changesByHref
import org.readium.navigator.web.common.WebDecorationTemplate
import org.readium.navigator.web.common.WebDecorationTemplates
import org.readium.navigator.web.internals.server.WebViewClient
import org.readium.navigator.web.internals.util.AbsolutePaddingValues
import org.readium.navigator.web.internals.util.absolutePadding
import org.readium.navigator.web.internals.util.getValue
import org.readium.navigator.web.internals.util.rememberUpdatedRef
import org.readium.navigator.web.internals.util.shift
import org.readium.navigator.web.internals.webapi.Decoration
import org.readium.navigator.web.internals.webapi.DelegatingDocumentApiListener
import org.readium.navigator.web.internals.webapi.DelegatingGesturesListener
import org.readium.navigator.web.internals.webapi.DelegatingReflowableApiStateListener
import org.readium.navigator.web.internals.webapi.DelegatingSelectionListener
import org.readium.navigator.web.internals.webapi.DocumentStateApi
import org.readium.navigator.web.internals.webapi.GesturesApi
import org.readium.navigator.web.internals.webapi.ReadiumCssApi
import org.readium.navigator.web.internals.webapi.ReflowableApiStateApi
import org.readium.navigator.web.internals.webapi.ReflowableDecorationApi
import org.readium.navigator.web.internals.webapi.ReflowableMoveApi
import org.readium.navigator.web.internals.webapi.ReflowableSelectionApi
import org.readium.navigator.web.internals.webapi.SelectionListenerApi
import org.readium.navigator.web.internals.webview.RelaxedWebView
import org.readium.navigator.web.internals.webview.WebView
import org.readium.navigator.web.internals.webview.WebViewScrollController
import org.readium.navigator.web.internals.webview.rememberWebViewState
import org.readium.navigator.web.reflowable.ReflowableWebDecoration
import org.readium.navigator.web.reflowable.ReflowableWebDecorationCssSelectorLocation
import org.readium.navigator.web.reflowable.ReflowableWebDecorationLocation
import org.readium.navigator.web.reflowable.ReflowableWebDecorationTextQuoteLocation
import org.readium.navigator.web.reflowable.css.ReadiumCssInjector
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.util.AbsoluteUrl
import timber.log.Timber

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
internal fun ReflowableResource(
    resourceState: ReflowableResourceState,
    servedUrl: AbsoluteUrl,
    webViewClient: WebViewClient,
    backgroundColor: Color,
    padding: AbsolutePaddingValues,
    scroll: Boolean,
    orientation: Orientation,
    layoutDirection: LayoutDirection,
    readiumCssInjector: ReadiumCssInjector,
    decorationTemplates: WebDecorationTemplates,
    decorations: ImmutableMap<String, List<ReflowableWebDecoration>>,
    actionModeCallback: ActionMode.Callback?,
    onSelectionApiChanged: (ReflowableSelectionApi?) -> Unit,
    onSelectionChanged: (DpRect?) -> Unit,
    onTap: (TapEvent) -> Unit,
    onLinkActivated: (AbsoluteUrl, String) -> Unit,
    onDecorationActivated: (DecorationListener.OnActivatedEvent<ReflowableWebDecorationLocation>) -> Unit,
    onLocationChange: () -> Unit,
    onDocumentResized: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        propagateMinConstraints = true
    ) {
        val webViewState = rememberWebViewState<RelaxedWebView>(
            url = servedUrl.toString()
        )

        var documentStateApi by remember(webViewState.webView) {
            mutableStateOf<DocumentStateApi?>(null)
        }

        var gesturesApi by remember(webViewState.webView) {
            mutableStateOf<GesturesApi?>(null)
        }

        var selectionListenerApi by remember(webViewState.webView) {
            mutableStateOf<SelectionListenerApi?>(null)
        }

        LaunchedEffect(webViewState.webView) {
            webViewState.webView?.let { webView ->
                gesturesApi = GesturesApi(webView)
                documentStateApi = DocumentStateApi(webView)
                selectionListenerApi = SelectionListenerApi(webView)
            }
        }

        var cssApi by remember(webViewState.webView) {
            mutableStateOf<ReadiumCssApi?>(null)
        }

        var decorationApi by remember(webViewState.webView) {
            mutableStateOf<ReflowableDecorationApi?>(null)
        }

        var selectionApi by remember(webViewState.webView) {
            mutableStateOf<ReflowableSelectionApi?>(null)
        }

        var moveApi by remember(webViewState.webView) {
            mutableStateOf<ReflowableMoveApi?>(null)
        }

        val decorations = remember(webViewState.webView) { mutableStateOf(decorations) }
            .apply { value = decorations }

        val showPlaceholder =
            remember(webViewState.webView) { mutableStateOf(true) }

        // Whether the document has been loaded and sized (i.e. its scroll ranges are final).
        // Until this is true, the initial progression move can silently no-op (WebView size 0),
        // so we must keep the placeholder covering the content to avoid a first-page flash.
        val documentSized =
            remember(webViewState.webView) { mutableStateOf(false) }

        val paddingShift = DpOffset(padding.left, padding.top)

        val onSelectionApiChangedRef by rememberUpdatedRef(onSelectionApiChanged)

        val onSelectionChangedRef by rememberUpdatedRef(onSelectionChanged)

        val scope = rememberCoroutineScope()

        LaunchedEffect(webViewState.webView, padding) {
            webViewState.webView?.let { webView ->
                val listener = DelegatingReflowableApiStateListener(
                    onCssApiAvailableDelegate = {
                        cssApi = ReadiumCssApi(webView)
                    },
                    onSelectionApiAvailableDelegate = {
                        selectionApi = ReflowableSelectionApi(webView, paddingShift)
                        onSelectionApiChangedRef(selectionApi)
                    },
                    onDecorationApiAvailableDelegate = {
                        decorationApi = ReflowableDecorationApi(webView, decorationTemplates)
                    },
                    onMoveApiAvailableDelegate = {
                        moveApi = ReflowableMoveApi(webView)
                    }
                )
                ReflowableApiStateApi(webView, listener)
            }
        }

        LaunchedEffect(
            documentStateApi,
            webViewState.webView,
            resourceState,
            showPlaceholder,
            orientation,
            layoutDirection
        ) {
            webViewState.webView?.let { webView ->
                documentStateApi?.let { documentStateApi ->
                    documentStateApi.listener = DelegatingDocumentApiListener(
                        onDocumentLoadedAndSizedDelegate = {
                            Timber.d("resource ${resourceState.index} onDocumentLoadedAndResized")
                            // The document is loaded and sized; show it and settle the position.
                            // The scroll controller is created earlier in onCreated so it is never
                            // null even if this signal stalls (see the note there).
                            documentSized.value = true
                            // Settle the position only after Chromium's native scroll range in the
                            // reading direction is final. The JS "sized" signal fires before the
                            // native computeHorizontalScrollRange()/computeVerticalScrollRange()
                            // catches up, and a move to a saved progression would then clamp to
                            // scroll 0 (first page). Poll briefly until the range is non-zero.
                            scope.launch {
                                val controller = resourceState.scrollController.value
                                // EBookReader patch (模块 F/G)：仅当需要跳往非章首位置（progression > 0 或锚点）时，
                                // 才短轮询等待 maxScrollX/Y > 0；单页章（如诗集一章一页）与章首目标 maxScroll 恒为 0，
                                // 跳过轮询可直接 0ms 撤除占位遮罩，消除 1.5–2s 白屏等待。
                                val targetProgression = when (val pending = resourceState.pendingLocation) {
                                    is ReflowableResourceLocation.Progression -> pending.value.value
                                    null -> resourceState.currentProgression?.value ?: 0.0
                                    else -> 1.0
                                }
                                if (controller != null && targetProgression > 0.001) {
                                    val deadline = System.currentTimeMillis() + 600
                                    while (System.currentTimeMillis() < deadline) {
                                        val ready = when (orientation) {
                                            Orientation.Vertical -> controller.maxScrollY > 0
                                            Orientation.Horizontal -> controller.maxScrollX > 0
                                        }
                                        if (ready) break
                                        delay(16)
                                    }
                                }
                                val scrollController = resourceState.scrollController.value
                                    ?: return@launch
                                when (val pending = resourceState.pendingLocation) {
                                    is ReflowableResourceLocation.HtmlId,
                                    is ReflowableResourceLocation.CssSelector,
                                    is ReflowableResourceLocation.TextAnchor,
                                    -> {
                                        // Wait for the MoveApi
                                    }
                                    is ReflowableResourceLocation.Progression -> {
                                        scrollController.moveToProgression(
                                            progression = pending.value.value,
                                            snap = !scroll,
                                            orientation = orientation,
                                            direction = layoutDirection
                                        )
                                        resourceState.acknowledgePendingLocation(
                                            location = pending,
                                            orientation = orientation,
                                            direction = layoutDirection
                                        )
                                        onLocationChange()
                                        showPlaceholder.value = false
                                    }
                                    null -> {
                                        scrollController.moveToProgression(
                                            progression = resourceState.currentProgression!!.value,
                                            snap = !scroll,
                                            orientation = orientation,
                                            direction = layoutDirection
                                        )

                                        resourceState.updateProgression(
                                            orientation = orientation,
                                            direction = layoutDirection
                                        )
                                        onLocationChange()
                                        showPlaceholder.value = false
                                    }
                                }
                            }
                        },
                        onDocumentResizedDelegate = {
                            Timber.d("resource ${resourceState.index} onDocumentResized")
                            resourceState.updateProgression(
                                orientation = orientation,
                                direction = layoutDirection
                            )
                            onDocumentResized.invoke()
                        }
                    )
                }
            }
        }

        val density = LocalDensity.current

        LaunchedEffect(moveApi, resourceState.scrollController.value) {
            moveApi?.let { moveApi ->
                resourceState.scrollController.value?.let { scrollController ->
                    snapshotFlow {
                        resourceState.pendingLocation
                    }.onEach { pendingLocation ->
                        pendingLocation?.let {
                            // 文档尺寸就绪前不要消费初始位置：此时原生滚动范围未就绪，
                            // moveToProgression 会被钳制到 scroll 0（第一页），保存的进度就此丢失。
                            // 初始位置交由 onDocumentLoadedAndSizedDelegate 在尺寸就绪后统一落位。
                            if (!documentSized.value) return@let
                            showPlaceholder.value = true

                            when (pendingLocation) {
                                is ReflowableResourceLocation.Progression -> {
                                    scrollController.moveToProgression(
                                        progression = pendingLocation.value.value,
                                        snap = !scroll,
                                        orientation = orientation,
                                        direction = layoutDirection
                                    )
                                }
                                else -> {
                                    val offset = when (pendingLocation) {
                                        is ReflowableResourceLocation.CssSelector -> {
                                            moveApi.getOffsetForLocation(
                                                progression = null,
                                                cssSelector = pendingLocation.value,
                                                orientation = orientation
                                            )
                                        }
                                        is ReflowableResourceLocation.TextAnchor -> {
                                            moveApi.getOffsetForLocation(
                                                progression = null,
                                                textAnchor = pendingLocation.value,
                                                orientation = orientation
                                            )
                                        }
                                        is ReflowableResourceLocation.HtmlId -> {
                                            moveApi.getOffsetForLocation(
                                                progression = null,
                                                htmlId = pendingLocation.value,
                                                orientation = orientation
                                            )
                                        }
                                    }
                                    offset?.let { offset ->
                                        scrollController.moveToOffset(
                                            offset = with(density) { offset.dp.roundToPx() },
                                            snap = !scroll,
                                            orientation = orientation,
                                        )
                                    }
                                }
                            }
                            resourceState.acknowledgePendingLocation(
                                location = pendingLocation,
                                orientation = orientation,
                                direction = layoutDirection
                            )
                            onLocationChange()
                            if (documentSized.value) showPlaceholder.value = false
                        }
                    }.launchIn(this)
                }
            }
        }

        LaunchedEffect(gesturesApi, selectionListenerApi, onTap, onLinkActivated, padding) {
            gesturesApi?.let { gesturesApi ->
                selectionListenerApi?.let { selectionListenerApi ->
                    var isSelecting = false
                    selectionListenerApi.listener = DelegatingSelectionListener(
                        onSelectionStartDelegate = { isSelecting = true },
                        onSelectionEndDelegate = {
                            isSelecting = false
                            // The programmatic selection was cleared (tap outside, menu action, or
                            // explicit clear). Hide the custom selection UI.
                            onSelectionChangedRef(null)
                        }
                    )

                    gesturesApi.listener = DelegatingGesturesListener(
                        onTapDelegate = { offset ->
                            // An on-going (programmatic) selection: this tap dismisses it. Native
                            // selection is disabled, so we must clear the selection ourselves and
                            // swallow the tap (otherwise it would also toggle the reader UI).
                            if (isSelecting) {
                                selectionApi?.clearSelection()
                                return@DelegatingGesturesListener
                            }

                            val shiftedOffset = offset + paddingShift
                            onTap(TapEvent(shiftedOffset))
                        },
                        onLinkActivatedDelegate = onLinkActivated,
                        onDecorationActivatedDelegate = { id, group, rect, offset ->
                            val decoration = decorations.value[group]?.firstOrNull { it.id.value == id }
                                ?: return@DelegatingGesturesListener

                            val event = DecorationListener.OnActivatedEvent(
                                decoration = decoration,
                                group = group,
                                rect = rect.shift(paddingShift),
                                offset = offset + paddingShift
                            )
                            onDecorationActivated(event)
                        }
                    )
                }
            }
        }

        LaunchedEffect(webViewState.webView, selectionApi, density, padding) {
            webViewState.webView?.let { webView ->
                selectionApi?.let { selectionApi ->
                    webView.setSelectionLongPressListener { xPx, yPx ->
                        val offset = DpOffset(
                            x = with(density) { xPx.toDp() },
                            y = with(density) { yPx.toDp() }
                        )
                        scope.launch {
                            try {
                                val selection = selectionApi.selectAtPoint(offset)
                                onSelectionChangedRef(selection?.selectionRect)
                            } catch (_: Throwable) {
                                // Selection failed; nothing to render.
                            }
                        }
                    }
                }
            }
        }

        LaunchedEffect(decorationApi, decorations) {
            decorationApi?.let { decorationApi ->
                var lastDecorations = emptyMap<String, List<ReflowableWebDecoration>>()
                snapshotFlow { decorations.value }
                    .onEach {
                        val oldAndUpdatesGroups = it.keys + lastDecorations.keys
                        for (group in oldAndUpdatesGroups) {
                            val updatedInGroup = it[group].orEmpty()
                            val lastInGroup = lastDecorations[group].orEmpty()
                            for ((_, changes) in lastInGroup.changesByHref(updatedInGroup)) {
                                for (change in changes) {
                                    when (change) {
                                        is DecorationChange.Added -> {
                                            val template = decorationTemplates[change.decoration.style::class]
                                                ?: continue
                                            decorationApi.addDecoration(change.decoration.toWebApiDecoration(template), group)
                                        }
                                        is DecorationChange.Moved -> {}
                                        is DecorationChange.Removed -> {
                                            decorationApi.removeDecoration(change.id, group)
                                        }
                                        is DecorationChange.Updated -> {
                                            decorationApi.removeDecoration(change.decoration.id, group)
                                            val template = decorationTemplates[change.decoration.style::class]
                                                ?: continue
                                            decorationApi.addDecoration(change.decoration.toWebApiDecoration(template), group)
                                        }
                                    }
                                }
                            }
                        }

                        lastDecorations = it
                    }.launchIn(this)
            }
        }

        LaunchedEffect(cssApi, readiumCssInjector) {
            val cssProperties = readiumCssInjector.userProperties.toCssProperties() +
                readiumCssInjector.rsProperties.toCssProperties()
            cssApi?.setProperties(cssProperties)
            // FIXME: resource is laid out again, so we should apply progression again
        }

        // Images served via shouldInterceptRequest decode asynchronously, often after the first
        // paint, and the WebView's hardware layer does not repaint on its own once the placeholder
        // is gone. Force a repaint WITHOUT a full document reflow: toggling the root transform via
        // a double requestAnimationFrame keeps the transform applied for one rendered frame and then
        // resets it. A display:none toggle would re-layout the whole chapter and freeze a just-settled
        // page turn, so we avoid it (and the delayed second run) entirely.
        LaunchedEffect(showPlaceholder.value) {
            if (!showPlaceholder.value) {
                val script = "(function(){var r=document.documentElement;var t=r.style.transform;" +
                    "r.style.transform='translateZ(0)';" +
                    "requestAnimationFrame(function(){requestAnimationFrame(function(){" +
                    "r.style.transform=t||'';});});})()"
                webViewState.webView?.evaluateJavascript(script, null)
            }
        }

        // Fallback: if the "document loaded and sized" signal never arrives (a preloaded off-screen
        // WebView whose requestAnimationFrame is throttled, or a stuck image decode), hide the
        // placeholder after a timeout so a chapter is never stranded behind a permanent black cover.
        // Healthy chapters complete sizing well before this, so the fallback is a no-op for them.
        LaunchedEffect(webViewState.webView) {
            webViewState.webView?.let {
                delay(1500)
                if (showPlaceholder.value) {
                    Timber.d("resource ${resourceState.index} placeholder fallback (timeout)")
                    showPlaceholder.value = false
                }
            }
        }

        // Hide content before initial position is settled
        if (showPlaceholder.value) {
            Box(
                modifier = Modifier
                    .background(backgroundColor)
                    .zIndex(1f)
                    .fillMaxSize(),
                content = {}
            )
        }

        LaunchedEffect(webViewState.webView, actionModeCallback) {
            webViewState.webView?.setCustomSelectionActionModeCallback(
                callback = actionModeCallback
            )
        }

        val orientationRef by rememberUpdatedRef(orientation)

        // Recreate WebView when Readium CSS layout changes because injected stuff depends on it
        key(readiumCssInjector.layout) {
            WebView(
                modifier = Modifier
                    .fillMaxSize()
                    .background(backgroundColor)
                    .absolutePadding(padding),
                state = webViewState,
                factory = { RelaxedWebView(it) },
                client = webViewClient,
                onCreated = { webview ->
                    webview.settings.javaScriptEnabled = true
                    webview.settings.setSupportZoom(false)
                    webview.settings.builtInZoomControls = false
                    webview.settings.displayZoomControls = false
                    webview.settings.loadWithOverviewMode = true
                    webview.settings.useWideViewPort = true
                    webview.isVerticalScrollBarEnabled = false
                    webview.isHorizontalScrollBarEnabled = false
                    webview.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    // Create the scroll controller immediately instead of gated on the JS
                    // "document loaded and sized" signal: a preloaded chapter WebView that is still
                    // off-screen can have its requestAnimationFrame throttled by Chromium, so that
                    // sizing signal may never fire. When it stalls, the controller stays null and
                    // consumeInWebview swallows every swipe — the chapter can neither turn pages nor
                    // scroll (a permanent black screen). The controller reads its scroll ranges
                    // lazily, so building it before the document is sized is safe.
                    resourceState.scrollController.value = WebViewScrollController(webview)
                    webview.setOnScrollChangeListener { view, scrollX, scrollY, oldScrollX, oldScrollY ->
                        resourceState.updateProgression(orientation, layoutDirection)
                        onLocationChange()
                    }
                    // Prevents vertical scrolling towards blank space.
                    // See https://github.com/readium/readium-css/issues/158
                    webview.setOnTouchListener { view, event ->
                        orientationRef == Orientation.Horizontal &&
                            event.action == MotionEvent.ACTION_MOVE
                    }
                },
                onDispose = {
                    resourceState.scrollController.value = null
                    Timber.d("resource ${resourceState.index} disposed")
                }
            )
        }
    }
}

private fun ReflowableWebDecoration.toWebApiDecoration(
    template: WebDecorationTemplate,
): Decoration {
    val element = template.element(style)
    val cssSelector = when (location) {
        is ReflowableWebDecorationCssSelectorLocation ->
            (location as ReflowableWebDecorationCssSelectorLocation).cssSelector
        is ReflowableWebDecorationTextQuoteLocation ->
            (location as ReflowableWebDecorationTextQuoteLocation).cssSelector
    }
    val textQuote = (location as? ReflowableWebDecorationTextQuoteLocation)?.textQuote

    return Decoration(
        id = id,
        style = style,
        element = element,
        cssSelector = cssSelector,
        textQuote = textQuote
    )
}
