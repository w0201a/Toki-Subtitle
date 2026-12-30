package io.github.meiyongai.toki.subtitle.hook

import android.view.View
import java.lang.ref.WeakReference

/** Owns exactly one page-mounted presenter. Native renderers and timeline callbacks only submit input. */
internal class SubtitleSessionPresenter(private val translator:NativeSubtitleTranslator?,
    private val configuration: () -> io.github.meiyongai.toki.subtitle.provider.ConfigSnapshot? = {
        io.github.meiyongai.toki.subtitle.provider.ConfigClient.effectiveSnapshotOrNull()
    }):AutoCloseable {
    private val controller=SubtitleDisplayController()
    private var anchor=WeakReference<View>(null)
    private var media=WeakReference<View>(null)
    private var selectedByPlayer=false
    private var video=""
    private var overlay:SubtitleOverlay?=null
    private val nativeViews=java.util.WeakHashMap<View,String>()
    private data class NativeFrame(var text:String,var visible:Boolean,val sequence:Long,val expanded:Boolean,
        var observed:WeakReference<android.widget.TextView> = WeakReference(null),var observedText:String?=null,
        var lastExpanded: String? = null)
    private val nativeFrames=java.util.WeakHashMap<View,NativeFrame>()
    private var nativeOwner=WeakReference<View>(null)
    private var sequence=0L
    private var diagnostic=""
    private var lastPosition: Long? = null
    private var lastPass = -1L
    private val awaitingAttach = java.util.WeakHashMap<View, View.OnAttachStateChangeListener>()
    private fun clearWaiting() {
        awaitingAttach.forEach { (view, listener) -> view.removeOnAttachStateChangeListener(listener) }
        awaitingAttach.clear()
    }
    private fun selectTrack(id: String): Boolean {
        val pass = translator?.playbackRevision ?: 0L
        val track = translator?.trackIdentity(id).orEmpty()
        val firstIdentity = controller.completesTrack(id, pass, track)
        if (!controller.select(id, pass, track)) return false
        if (!firstIdentity) {
            clearWaiting()
            nativeFrames.clear()
            nativeOwner.clear()
            lastPosition = null
        }
        return true
    }
    private var drawTree:android.view.ViewTreeObserver?=null
    // Native renderers can post TextView updates after their frame callback returns.
    // Observe only the proven current renderer; no wall-clock expiry or global setText hook.
    private val nativeDraw=android.view.ViewTreeObserver.OnPreDrawListener {
        val before=controller.frame();syncNativeInput()
        if(controller.frame()!=before)render()
        true
    }
    private fun watchDraw(view:View?) {
        val tree=view?.viewTreeObserver
        if(drawTree===tree)return
        drawTree?.takeIf{it.isAlive}?.removeOnPreDrawListener(nativeDraw)
        drawTree=tree;tree?.addOnPreDrawListener(nativeDraw)
    }
    fun select(view:View?,id:String,player:View?=null) {
        if(id.isBlank())return
        selectedByPlayer=true
        if (media.get() !== player) media = WeakReference(player)
        bind(view,id)
    }
    private fun samePage(current: View?, incoming: View?): Boolean {
        if (current == null || incoming == null || current === incoming) return true
        return SubtitleFrameGuard.samePage(SubtitleVideoPage.cell(current), SubtitleVideoPage.cell(incoming))
    }

    private fun bind(view:View?,id:String) {
        if(id.isBlank())return
        val oldAnchor=anchor.get()
        val changed=video!=id || !samePage(oldAnchor,view)
        if(changed) {
            // Drop both the cached native sentence and timeline position when a cell is reused.
            overlay?.close()
            overlay=null
            clearWaiting()
            nativeViews.clear()
            nativeFrames.clear()
            nativeOwner.clear()
            lastPosition=null
            controller.select("",-1,"")
            video=id
            anchor=WeakReference(view)
        }
        else if(view!=null && oldAnchor!==view && (oldAnchor==null || view.isAttachedToWindow &&
                (SubtitleVideoPage.isCell(view) || !oldAnchor.isAttachedToWindow || !oldAnchor.getGlobalVisibleRect(android.graphics.Rect()) ||
                    oldAnchor.rootView!==view.rootView || oldAnchor in nativeViews && view !in nativeViews))){
            // Commit a usable replacement on this callback, even while playback is paused.
            overlay?.close();overlay=null;anchor=WeakReference(view)
        }
        watchDraw(anchor.get())
        val identityChanged=selectTrack(id)
        if(changed||identityChanged||oldAnchor!==anchor.get())render()
    }
    fun native(root:View,id:String,state:String,text:String) {
        awaitingAttach.remove(root)?.let(root::removeOnAttachStateChangeListener)
        if(id.isBlank()){reportInput("missing-id",state,text.length,root);return}
        if(root.isAttachedToWindow) {
            val current=anchor.get()
            if (id == video && !SubtitleFrameGuard.acceptsWindow(
                    current?.takeIf { it.isAttachedToWindow }?.rootView, root.rootView)) {
                reportInput("other-window", state, text.length, root)
                return
            }
            if (id == video && !SubtitleFrameGuard.acceptsRenderer(
                    selectedByPlayer, current?.isAttachedToWindow == true, samePage(current, root))) {
                reportInput("other-cell", state, text.length, root)
                return
            }
            // Without the optional player hooks use the visible renderer as a fallback only
            // after the previous page left. Neighbour preloading must not select the video.
            val previousGone=current==null || !current.isAttachedToWindow ||
                !current.getGlobalVisibleRect(android.graphics.Rect())
            if(video.isBlank() || id==video && (current==null || !current.isAttachedToWindow) ||
                !selectedByPlayer && id!=video && previousGone && state=="EXPANDED" &&
                    root.getGlobalVisibleRect(android.graphics.Rect())) bind(root,id)
        }
        if(id!=video){
            // A recycled renderer can still receive a late frame from the previous page.
            // Its old video ID alone is never authority to evict the current live owner.
            if(nativeOwner.get()===root && root.isAttachedToWindow) {
                // The host may already have applied that obsolete callback to its TextView.
                // Do not rediscover the rejected text on the very next pre-draw.
                nativeFrames[root]?.let { frame ->
                    frame.observed.get()?.let { frame.observedText=it.text.toString() }
                }
            } else if(nativeViews.remove(root)!=null){
                nativeFrames.remove(root)
                if(nativeOwner.get()===root)nativeOwner.clear()
                syncNativeInput();render()
            }
            reportInput("other-video",state,text.length,root);return
        }
        if(!root.isAttachedToWindow){
            if(nativeOwner.get()===root){nativeFrames.remove(root);nativeOwner.clear();syncNativeInput();render()}
            // A renderer can emit its only frame before it is attached. Replay just the latest
            // verified frame, while the same selected page, play pass and track still own it.
            if (id == video && selectedByPlayer && state == "EXPANDED" && awaitingAttach.size < 8) {
                val pass = translator?.playbackRevision ?: 0L
                val track = translator?.trackIdentity(id).orEmpty()
                val listener = object : View.OnAttachStateChangeListener {
                    override fun onViewDetachedFromWindow(v: View) = Unit
                    override fun onViewAttachedToWindow(v: View) {
                        v.removeOnAttachStateChangeListener(this)
                        if (awaitingAttach.remove(v) !== this || !SubtitleFrameGuard.acceptsAttachment(
                                id, video, pass, translator?.playbackRevision ?: 0L,
                                track, translator?.trackIdentity(id).orEmpty())) return
                        // Use the normal window check and bind the renderer when getVideoView()
                        // is still null or detached. Do not lose the only frame while paused.
                        native(v, id, state, text)
                    }
                }
                awaitingAttach[root] = listener
                root.addOnAttachStateChangeListener(listener)
            }
            reportInput("detached",state,text.length,root);return
        }
        nativeViews[root]=id
        selectTrack(id)
        val owner = nativeOwner.get()
        // Some creator captions only ever arrive as HIDDEN with visibly matching text.
        // Once the active renderer ends an expanded line, a stale child must not revive it.
        val previous = nativeFrames[root]?.lastExpanded
        val ending = state == "HIDDEN" && previous != null && (text.isBlank() ||
            previous == text || CaptionTimeline.normalize(previous) == CaptionTimeline.normalize(text))
        val visible=text.isNotBlank()&&(state=="EXPANDED" || state=="HIDDEN"&&!ending&&matchingVisibleText(root,text))
        nativeFrames[root]=NativeFrame(text,visible,++sequence,state=="EXPANDED").also { frame ->
            // One renderer can clear its child, emit an empty hide, then report the old
            // line again. Keep the last expanded line for that renderer and pass only.
            frame.lastExpanded = when {
                state == "EXPANDED" -> text.takeIf { it.isNotBlank() } ?: previous
                ending -> previous
                else -> null
            }
            rendererText(root,text)?.let { frame.observed=WeakReference(it);frame.observedText=it.text.toString() }
        }
        // EXPANDED can briefly carry an empty frame before the renderer posts its next TextView text.
        // Keep watching that current owner (or the first candidate), but never let an empty sibling steal it.
        if(visible || state=="EXPANDED"&&(owner==null||owner===root))nativeOwner=WeakReference(root)
        if(!visible&&state!="EXPANDED"&&owner===root)nativeOwner.clear() // Explicit hiding must not resurrect an older sentence.
        reportInput(if(visible)"accepted-visible"else"accepted-hidden",state,text.length,root)
        syncNativeInput()
        render()
    }
    private var lastInput=""
    private fun reportInput(reason:String,state:String,chars:Int,root:View){
        val detail="reason=$reason state=$state chars=$chars attached=${root.isAttachedToWindow} shown=${root.isShown} size=${root.width}x${root.height}"
        if(detail!=lastInput){lastInput=detail;HookRuntime.event("SubtitleInput",detail)}
    }
    // A recycled TextView can stay attached to the same window under another renderer.
    private fun belongsToRenderer(label: View, renderer: View): Boolean {
        var view: View? = label
        while (view != null) {
            if (view === renderer) return true
            view = view.parent as? View
        }
        return false
    }

    private fun syncNativeInput(){
        val root=nativeOwner.get()
        val current = anchor.get()
        val live=root?.takeIf{it.isAttachedToWindow && it.rootView===current?.rootView && samePage(current, it)}
        // Renderer geometry is not playback visibility: clean/custom mode can collapse the native container.
        // The single overlay independently verifies the selected player page before displaying anything.
        if(live==null)nativeOwner.clear()
        val selected=live?.let{nativeFrames[it]}
        if(live!=null&&selected!=null) {
            val previous = selected.observed.get()?.takeIf { it.isAttachedToWindow && belongsToRenderer(it, live) }
            val observed=previous ?: rendererText(live,selected.text)
            if(observed!=null) {
                if(previous==null)selected.observed=WeakReference(observed)
                val actual=observed.text.toString()
                if(actual!=selected.observedText && (previous!=null || !selected.visible || selected.observedText != null)) {
                    selected.observedText=actual;selected.text=actual;selected.visible=actual.isNotBlank()
                    if (selected.expanded && selected.visible) selected.lastExpanded = actual
                    HookRuntime.event("SubtitleInput","reason=renderer-text-changed chars=${actual.length} sequence=${selected.sequence}")
                } else if(previous==null)selected.observedText=actual
            }
        }
        controller.native(video,translator?.playbackRevision?:0,selected?.text.orEmpty(),selected?.visible==true)
    }
    fun nativeRevision(root:View):Long=nativeFrames[root]?.sequence?:0L
    private fun matchingVisibleText(root:View,text:String):Boolean {
        if(text.isBlank())return false
        val pending=ArrayDeque<View>();pending.add(root);var inspected=0;var count=0
        while(pending.isNotEmpty()&&inspected++<32){val view=pending.removeFirst()
            if(view is android.widget.TextView&&view.text.toString()==text&&view.isShown)count++
            if(view is android.view.ViewGroup)for(i in 0 until minOf(view.childCount,32-inspected))pending.add(view.getChildAt(i))
        };return count==1
    }
    fun progress(view:View?,id:String,position:Long,player:View?=null) {
        if(id.isBlank() || selectedByPlayer && id!=video)return
        select(view,id,player)
        syncNativeInput()
        lastPosition = position
        lastPass = translator?.playbackRevision ?: 0L
        val ready=translator?.timelineReady(id)==true && translator.canPrefetch(id)
        val cue=if(ready)translator?.cueRangeAt(id,position)else null
        controller.progress(id,translator?.playbackRevision?:0,ready,cue)
        val frame=controller.frame()
        val detail="source=${frame.source} pass=${frame.pass} track=${frame.track.take(8)} ready=$ready range=${frame.startMs}:${frame.endMs} blank=${frame.text.isBlank()} nativeOwners=${nativeFrames.size}"
        if(detail!=diagnostic){diagnostic=detail;HookRuntime.event("SubtitleSession",detail+" positionMs=$position")}
        render()
    }
    fun timelineUpdated(id: String) {
        val position = lastPosition ?: return
        if (selectedByPlayer && id == video && translator?.playbackRevision == lastPass && translator.timelineReady(id)) {
            progress(anchor.get(), id, position, media.get())
        }
    }
    fun refresh() {
        anchor.get()?.postInvalidateOnAnimation()
    }
    private fun render() {
        val view=anchor.get()?:return
        val frame=controller.frame()
        val binding=overlay?:SubtitleOverlay(view,translator,timelineSource=true,singleOwner=true,
            mediaView={media.get()},
            nativeSources={nativeViews.keys.filter{nativeViews[it]==video && samePage(view, it)}},
            authoritativeGap={controller.frame().source=="timeline"&&controller.frame().text.isBlank()},configuration=configuration).also{overlay=it}
        binding.update(if(frame.text.isBlank())"HIDDEN"else"EXPANDED",frame.text,frame.video)
        // Every submitted frame is rendered on the host main thread; normal pre-draw also handles geometry.
        binding.onPreDraw()
    }
    fun hit(activity:android.app.Activity,x:Float,y:Float):SubtitleOverlay?=overlay?.takeIf{it.hit(activity,x,y)}
    override fun close(){clearWaiting();lastPosition=null;watchDraw(null);overlay?.close();overlay=null;nativeViews.clear();nativeFrames.clear();nativeOwner.clear();video="";selectedByPlayer=false;anchor.clear();media.clear();controller.select("",-1,"")}
}

internal fun rendererText(root:View,text:String):android.widget.TextView? {
    val pending=ArrayDeque<View>();pending.add(root);val candidates=mutableListOf<android.widget.TextView>();var inspected=0
    while(pending.isNotEmpty()&&inspected++<32) {
        val view=pending.removeFirst()
        if(view is android.widget.TextView)candidates+=view
        if(view is android.view.ViewGroup)for(i in 0 until minOf(view.childCount,(32-inspected-pending.size).coerceAtLeast(0)))pending.add(view.getChildAt(i))
    }
    return candidates.filter{it.text.toString()==text}.singleOrNull()?:candidates.singleOrNull()
}
