/*******************************************************************************
 * This file is part of RedReader.
 *
 * RedReader is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * RedReader is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with RedReader.  If not, see <http://www.gnu.org/licenses/>.
 ******************************************************************************/
package org.quantumbadger.redreader.reddit.prepared

import androidx.appcompat.app.AppCompatActivity

import org.quantumbadger.redreader.R
import org.quantumbadger.redreader.common.General
import org.quantumbadger.redreader.common.PrefsUtility
import org.quantumbadger.redreader.common.StringUtils
import org.quantumbadger.redreader.common.UriString
import org.quantumbadger.redreader.reddit.PostCommentSort
import org.quantumbadger.redreader.reddit.kthings.MaybeParseError
import org.quantumbadger.redreader.reddit.kthings.RedditIdAndType
import org.quantumbadger.redreader.reddit.kthings.RedditPost
import org.quantumbadger.redreader.reddit.prepared.bodytext.BodyElement
import org.quantumbadger.redreader.reddit.prepared.bodytext.BodyElementInlineMedia
import org.quantumbadger.redreader.reddit.prepared.html.HtmlReader
import org.quantumbadger.redreader.reddit.prepared.html.InlineMediaCollector
import org.quantumbadger.redreader.reddit.things.RedditThingWithIdAndType
import java.util.regex.Pattern

private val youtubeWatchPattern = Pattern.compile("[?&]v=([A-Za-z0-9_-]{11})")
private val youtubeShortLinkPattern = Pattern.compile("youtu\\.be/([A-Za-z0-9_-]{11})")
private val youtubePathPattern =
	Pattern.compile("youtube\\.[\\w.]+/(?:shorts|live|embed|v)/([A-Za-z0-9_-]{11})")

private fun parseYoutubeId(url: String?): String? {

	if (url == null || !url.contains("youtu")) {
		return null
	}

	for (pattern in listOf(
		youtubeWatchPattern,
		youtubeShortLinkPattern,
		youtubePathPattern
	)) {
		val matcher = pattern.matcher(url)
		if (matcher.find()) {
			return matcher.group(1)
		}
	}

	return null
}

class RedditParsedPost(
	activity: AppCompatActivity,
	val src: RedditPost,
	parseSelfText: Boolean
) : RedditThingWithIdAndType {

	private val mInlineMediaCollector: InlineMediaCollector? = run {

		val enabled = parseSelfText
				&& src.selftext_html != null
				&& PrefsUtility.images_inline_post_media()
					.isEnabled(General.isConnectionWifi(activity))
				&& (!src.over_18 || PrefsUtility.images_inline_image_previews_nsfw())
				&& (!src.spoiler || PrefsUtility.images_inline_image_previews_spoiler())

		if (!enabled) {
			null
		} else {
			val resolver = InlineMediaResolver(
				src.media_metadata,
				PrefsUtility.images_inline_comment_media_giphy())

			if (resolver.isEmpty()) {
				null
			} else {
				InlineMediaCollector(resolver)
			}
		}
	}

	/**
	 * The images and GIFs displayed in the body of this post.
	 */
	val inlineMedia: List<BodyElementInlineMedia>
		get() = mInlineMediaCollector?.generated ?: emptyList()

	val title: String = src.title?.decoded?.replace('\n', ' ')?.trim() ?: "[null]"

	val url: UriString?
	val youtubeId: String?
	val crosspostParent: String?
	val selfText: BodyElement?
	val flairText: String?
	val domain: String

	val permalink = src.permalink.decoded
	val isStickied = src.stickied
	val thumbnailUrl = UriString.fromNullable(src.thumbnail?.decoded)

	val isPreviewEnabled = src.preview?.enabled == true

	val isVideoPreview = src.is_video
			|| src.preview?.images?.get(0)?.variants?.mp4 != null
			|| src.preview?.reddit_video_preview != null
			|| (when (src.domain?.decoded) {
		"v.redd.it", "streamable.com", "gfycat.com" -> true
		else -> false
	})

	// Progressive MP4 for the post's video, when Reddit provides one
	// (much faster to grab a frame from than resolving the HLS stream).
	val videoFallbackUrl: UriString?
		get() {
			val raw = src.media?.reddit_video?.fallback_url?.decoded
				?: src.preview?.reddit_video_preview?.fallback_url?.decoded
			return UriString.fromNullable(raw?.takeIf { it.isNotEmpty() })
		}

	// A still frame for the video, when Reddit supplies an image URL alongside it.
	// Video streams (.mp4/.m3u8/.webm) are skipped so Picasso doesn't try to decode
	// video bytes as an image.
	val videoPosterImage: ImagePreviewDetails?
		get() {
			val preview = src.preview?.reddit_video_preview ?: return null

			val url = preview.scrubber_media_url?.decoded
				?: preview.fallback_url?.decoded
			if(url.isNullOrEmpty() || isVideoFileUrl(url)) {
				return null
			}

			return ImagePreviewDetails(
				UriString(url),
				preview.width ?: 0,
				preview.height ?: 0)
		}

	private fun isVideoFileUrl(url: String): Boolean {
		val path = StringUtils.asciiLowercase(url.substringBefore('?').substringBefore('#'))
		return path.endsWith(".mp4")
			|| path.endsWith(".m3u8")
			|| path.endsWith(".webm")
			|| path.endsWith(".mpd")
	}

	val suggestedCommentSort: PostCommentSort?
		get() = if (src.suggested_sort == null) {
			null
		} else PostCommentSort.lookup(src.suggested_sort)

	val isArchived = src.archived

	val isLocked = src.locked

	val canModerate = src.can_mod_post

	val author: String?
		get() = src.author?.decoded

	val distinguished: String?
		get() = src.distinguished

	val rawSelfTextMarkdown = src.selftext?.decoded

	val isSpoiler = src.spoiler

	val unescapedSelfText = src.selftext?.decoded

	val subreddit = src.subreddit.decoded

	// TODO do we still need this? I think it's because we add the score at a later point
	val scoreExcludingOwnVote: Int
		get() {
			var score = src.score
			when (src.likes) {
				true -> score--
				false -> score++
				null -> {}
			}
			return score
		}

	val commentCount = src.num_comments

	val goldAmount = src.gilded

	val isCrosspost = src.crosspost_parent

	val isNsfw = src.over_18

	val createdTimeUTC = src.created_utc.value

	val isSelfPost = src.is_self

	val upvotePercentage = src.upvote_ratio?.times(100.0)?.toInt()

    init {

		url = src.findUrl()

		youtubeId = parseYoutubeId(url?.value)

		crosspostParent = src.crosspost_parent

		selfText = if (parseSelfText && src.selftext_html != null) {
			HtmlReader.parse(src.selftext_html.decoded, activity, mInlineMediaCollector)
		} else {
			null
		}

		flairText = if (src.link_flair_text != null && src.link_flair_text.decoded.isNotEmpty()) {
			src.link_flair_text.decoded
		} else {
			null
		}

		domain = src.domain?.decoded ?: activity.getString(R.string.post_domain_deleted)
    }

	// Lazily built inputs of getGalleryPreview; see there for why they are cached.
	private var mGalleryPreview: GalleryPreview? = null

    override fun getIdAlone(): String {
        return src.idAlone
    }

    override fun getIdAndType(): RedditIdAndType {
        return src.idAndType
    }

	fun hasSelfText(): Boolean {
		return rawSelfTextMarkdown != null && rawSelfTextMarkdown.length > 1
	}

    data class ImagePreviewDetails(
		@JvmField val url: UriString,
		@JvmField val width: Int,
		@JvmField val height: Int
	)

    fun getPreview(minWidth: Int, minHeight: Int): ImagePreviewDetails? {
		val preview = src.preview?.images?.get(0)?.let {
			selectPreviewDetails(it.source, it.resolutions, minWidth, minHeight)
		}
		return preview ?: getGalleryPreview(minWidth, minHeight)
	}

    fun getPreviewMP4(minWidth: Int, minHeight: Int)
		= src.preview?.images?.get(0)?.variants?.mp4?.let {
			selectPreviewDetails(it.source, it.resolutions, minWidth, minHeight)
		}

    // Gallery posts ("multiple images") don't include a preview field in the
    // reddit API response; use the first image from media_metadata instead, so
    // they can be shown like any other image post (e.g. in grid/column view).
    private fun getGalleryPreview(minWidth: Int, minHeight: Int): ImagePreviewDetails? {

		val cached = mGalleryPreview

		if(cached != null) {
			return selectPreviewDetails(
				cached.source,
				cached.resolutions,
				minWidth,
				minHeight)
		}

		val galleryData = src.gallery_data ?: return null

		val firstItem = (galleryData.items.firstOrNull() as? MaybeParseError.Ok)?.value
			?: return null

		val mediaMetadataEntry = (src.media_metadata?.get(firstItem.media_id)
			as? MaybeParseError.Ok)?.value ?: return null

		val sourceDetails = mediaMetadataEntry.s?.let { source ->
			(source.u ?: source.mp4 ?: source.gif)?.let {
				RedditPost.Preview.ImageDetails(
					it,
					source.x.toInt(),
					source.y.toInt())
			}
		}

		val resolutionDetails = mediaMetadataEntry.p?.mapNotNull { meta ->
			val url = meta.u ?: meta.mp4 ?: meta.gif ?: return@mapNotNull null
			RedditPost.Preview.ImageDetails(url, meta.x.toInt(), meta.y.toInt())
		}

		// Building the resolution ladder costs one object per resolution of the first
		// gallery image, and the preview is looked up again for every bind of this
		// post (grid image, inline preview, accessibility text), so the inputs are
		// cached. They cannot change, as this object wraps an immutable post.
		mGalleryPreview = GalleryPreview(sourceDetails, resolutionDetails)

		return selectPreviewDetails(
			sourceDetails,
			resolutionDetails,
			minWidth,
			minHeight)
	}

    private class GalleryPreview(
		val source: RedditPost.Preview.ImageDetails?,
		val resolutions: List<RedditPost.Preview.ImageDetails>?)

    // Number of images in a gallery ("multiple images") post, 0 otherwise.
    fun getGalleryImageCount(): Int {
		return src.gallery_data?.items?.size ?: 0
	}

	// Picks which preview image to use for a requested display size.
	//
	// The candidates are Reddit's resolution ladder, plus the source (the full
	// resolution original) as a last resort. Picking from the ladder first is what
	// keeps a small grid card from downloading the original: when no rung is big
	// enough for the requested size, the original would otherwise win merely by
	// being the largest candidate.
	//
	// @JvmStatic so it can be unit tested without constructing a parsed post.
	companion object {

	@JvmStatic
	fun selectPreviewDetails(
		source: RedditPost.Preview.ImageDetails?,
		resolutions: List<RedditPost.Preview.ImageDetails>?,
		minWidth: Int,
		minHeight: Int
    ): ImagePreviewDetails? {

		val resolutionList = resolutions

		if (resolutionList.isNullOrEmpty()) {
			// Some previews carry only a source image with no resolution
			// ladder; use it directly rather than dropping the preview
			// entirely (which would fall back to the tiny thumbnail).
			return source?.takeIf { isUsablePreviewDetails(it, source) }?.run {
				ImagePreviewDetails(UriString(url.decoded), width, height)
			}
		}

		// Pick from the resolution ladder first. The source is the full resolution
		// original, so it must not win just by being the largest candidate: when no
		// rung reaches the requested size, choosing it would download the original
		// (megabytes) for a card that is a fraction of the screen.
		var best: RedditPost.Preview.ImageDetails? = null

		for (resolution in resolutionList) {

			if (!isUsablePreviewDetails(resolution, source)) {
				continue
			}

			val use = if (best == null) {
				true
			} else if ((best.width < minWidth || best.height < minHeight)
				&& (resolution.width > best.width || resolution.height > best.height)
			) {
				true
			} else if (resolution.width < best.width
					&& resolution.height < best.height
					&& resolution.width >= minWidth
					&& resolution.height >= minHeight) {
				true
			} else {
				false
			}

			if (use) {
				best = resolution
			}
		}

		// Only fall back to the source when the ladder offered nothing usable, or
		// when the best rung is still below the requested width and the source itself
		// fits within a reasonable card budget (avoiding upscaling a tiny 320px rung
		// when the original is e.g. 500-1080px, while still excluding multi-megabyte
		// 3000px+ originals).
		if (source != null && isUsablePreviewDetails(source, source)) {
			if (best == null) {
				best = source
			} else if (best.width < minWidth
				&& source.width <= maxOf(minWidth, 1080)
				&& source.width > best.width
			) {
				best = source
			}
		}

		return best?.run {
			ImagePreviewDetails(UriString(url.decoded), width, height)
		}
	}

	private fun isUsablePreviewDetails(
		candidate: RedditPost.Preview.ImageDetails,
		source: RedditPost.Preview.ImageDetails?
	): Boolean {

		if (candidate.width < 50 || candidate.height < 50) {
			return false
		}

		if (candidate.width > 3000 || candidate.height > 3000) {
			return false
		}

		val sourceWidth = source?.width
		val sourceHeight = source?.height

		if (sourceWidth != null && sourceHeight != null && sourceWidth > 0) {

			val estimatedRealHeight =
				(sourceHeight.toDouble() / sourceWidth.toDouble() * candidate.width).toInt()

			if (estimatedRealHeight > 3000) {
				return false
			}
		}

		return true
	}
	}
}

