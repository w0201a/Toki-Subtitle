package io.github.meiyongai.toki.subtitle.hook
import org.junit.Assert.*
import io.github.meiyongai.toki.subtitle.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class CommentStickerRoutingTest {
 class StickerComment { fun getStickerStruct(): Any = Any() }
 class TextComment { fun getStickerStruct(): Any? = null }
 @Test fun stickerMenusHavePriorityOverOrdinaryTextTranslationFallback() {
  assertTrue(CommentStickerDownloadHook.isStickerComment(StickerComment()))
  assertFalse(CommentStickerDownloadHook.isStickerComment(TextComment()))
  assertFalse(CommentStickerDownloadHook.isStickerComment(Any()))
 }
 @Test fun mixedTextKeepsBothStickerActionsAndNativeComments() {
    assertEquals(listOf(R.string.sticker_download, R.string.sticker_export, R.string.manual_comment_translate,
        R.string.sticker_more), CommentStickerDownloadHook.menuActions(true))
    assertEquals(listOf(R.string.sticker_download, R.string.sticker_export, R.string.sticker_more),
        CommentStickerDownloadHook.menuActions(false))
 }
 @Test fun cachedRowsOfferOnlyTheirOwnDistinctStickers() {
    val image = OfflineCommentData.Media("image", OfflineCommentData.MediaKind.IMAGE, emptyList())
    val sticker = OfflineCommentData.Media("a", OfflineCommentData.MediaKind.STICKER, emptyList())
    val text = OfflineCommentData.Row("row", "", "", "", "text", null, "", 0, 0)
    assertTrue(text.stickers().isEmpty())
    assertTrue(text.copy(media = listOf(image)).stickers().isEmpty())
    assertEquals(listOf(sticker), text.copy(source = "", media = listOf(sticker)).stickers())
    assertEquals(listOf(sticker, sticker.copy(id = "b")), text.copy(media = listOf(
        image, sticker, sticker.copy(id = "b"), sticker)).stickers())
 }
}
