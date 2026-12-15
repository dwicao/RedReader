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

package org.quantumbadger.redreader.test.reddit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.quantumbadger.redreader.common.time.TimestampUTC
import org.quantumbadger.redreader.reddit.kthings.ImageMetadata
import org.quantumbadger.redreader.reddit.kthings.MaybeParseError
import org.quantumbadger.redreader.reddit.kthings.RedditIdAndType
import org.quantumbadger.redreader.reddit.kthings.RedditMediaMetadata
import org.quantumbadger.redreader.reddit.kthings.RedditPost
import org.quantumbadger.redreader.reddit.kthings.RedditTimestampUTC
import org.quantumbadger.redreader.reddit.kthings.UrlEncodedString
import org.quantumbadger.redreader.reddit.prepared.FavouritePostStore

class FavouritePostStoreTest {

	private fun post(id: String, title: String) = RedditPost(
		id = id,
		name = RedditIdAndType("t3_$id"),
		title = UrlEncodedString(title),
		subreddit = UrlEncodedString("test"),
		num_comments = 3,
		score = 42,
		permalink = UrlEncodedString("/r/test/comments/$id"),
		created_utc = RedditTimestampUTC(TimestampUTC.ZERO)
	)

	@Test
	fun postRoundTrip() {
		val original = post("abc123", "Some title")
		val restored = FavouritePostStore.deserializePost(
			FavouritePostStore.serializePost(original))

		assertEquals(original.id, restored?.id)
		assertEquals(original.title, restored?.title)
		assertEquals(original.name, restored?.name)
		assertEquals(original.permalink, restored?.permalink)
	}

	@Test
	fun postWithUnparseableMediaMetadataRoundTrips() {

		// Regression test for "Cannot encode error type: Err(error=
		// MissingFieldException: Fields [e, m, s, id] are required for
		// RedditMediaMetadata)". Favouriting a gallery post whose
		// media_metadata contains an entry Reddit sent in a shape the model
		// cannot represent used to crash when the post was serialised for
		// storage.
		val badEntry: MaybeParseError<RedditMediaMetadata> = MaybeParseError.Err(
			RuntimeException("Fields [e, m, s, id] are required"))

		val badGalleryItem: MaybeParseError<RedditPost.GalleryData.GalleryItem> =
			MaybeParseError.Err(RuntimeException("media_id is required"))

		val original = post("abc123", "Gallery post").copy(
			url = UrlEncodedString("https://www.reddit.com/gallery/abc123"),
			media_metadata = mapOf(
				UrlEncodedString("bad") to badEntry,
				UrlEncodedString("invalid") to MaybeParseError.Ok(
					RedditMediaMetadata(status = "invalid")),
				UrlEncodedString("image") to MaybeParseError.Ok(
					RedditMediaMetadata(
						status = "valid",
						e = "Image",
						m = "image/jpeg",
						s = ImageMetadata(
							x = 100,
							y = 100,
							u = UrlEncodedString("https://i.redd.it/image.jpg")),
						id = "image"))),
			gallery_data = RedditPost.GalleryData(listOf(
				badGalleryItem,
				MaybeParseError.Ok(
					RedditPost.GalleryData.GalleryItem(UrlEncodedString("image"))))))

		val restored = FavouritePostStore.deserializePost(
			FavouritePostStore.serializePost(original))

		assertEquals(original.id, restored?.id)
		assertEquals(original.title, restored?.title)

		// Entries which could not be parsed do not crash the encode and are
		// not dropped along with the rest of the post: the gallery item
		// (which has a required field) comes back as Err, and the media
		// entry comes back with no usable media in it
		val bad = restored?.media_metadata?.get(UrlEncodedString("bad"))
		val badMedia = (bad as? MaybeParseError.Ok<RedditMediaMetadata>)?.value
		assertTrue(
			bad is MaybeParseError.Err
					|| (badMedia != null && badMedia.status == null
					&& badMedia.s == null))
		assertTrue(
			restored?.gallery_data?.items?.get(0) is MaybeParseError.Err)

		val invalid = restored?.media_metadata?.get(UrlEncodedString("invalid"))
		assertTrue(invalid is MaybeParseError.Ok)
		val invalidOk = invalid as MaybeParseError.Ok<RedditMediaMetadata>
		assertEquals("invalid", invalidOk.value.status)
		assertNull(invalidOk.value.s)

		val image = restored?.media_metadata?.get(UrlEncodedString("image"))
		assertTrue(image is MaybeParseError.Ok)
		val imageOk = image as MaybeParseError.Ok<RedditMediaMetadata>
		assertEquals("Image", imageOk.value.e)
		assertEquals(
			UrlEncodedString("https://i.redd.it/image.jpg"), imageOk.value.s?.u)

		val galleryItem = restored?.gallery_data?.items?.get(1)
		assertTrue(galleryItem is MaybeParseError.Ok)
		val galleryItemOk =
			galleryItem as MaybeParseError.Ok<RedditPost.GalleryData.GalleryItem>
		assertEquals(UrlEncodedString("image"), galleryItemOk.value.media_id)
	}

	@Test
	fun corruptPostReturnsNull() {
		assertNull(FavouritePostStore.deserializePost("{not json"))
	}

	@Test
	fun storeRoundTrip() {
		val entries = mapOf(
			"abc123" to FavouritePostStore.serializePost(post("abc123", "First")),
			"def456" to FavouritePostStore.serializePost(post("def456", "Second")))

		val restored = FavouritePostStore.deserializeStore(
			FavouritePostStore.serializeStore(entries))

		assertEquals(entries.keys, restored.keys)

		val first = FavouritePostStore.deserializePost(restored.getValue("abc123"))
		assertEquals("First", first?.title?.decoded)
	}

	@Test
	fun corruptStoreReturnsEmpty() {
		assertEquals(
			emptyMap<String, String>(),
			FavouritePostStore.deserializeStore("{not json"))
	}

	@Test
	fun scoreFormatsCompactly() {
		assertEquals("42", FavouritePostStore.formatScoreCompact(42))
		assertEquals("1.5K", FavouritePostStore.formatScoreCompact(1500))
		assertEquals("23.6K", FavouritePostStore.formatScoreCompact(23567))
		assertEquals("1.2M", FavouritePostStore.formatScoreCompact(1234567))
		assertEquals("1M", FavouritePostStore.formatScoreCompact(999999))
		assertEquals("-2.5K", FavouritePostStore.formatScoreCompact(-2500))
	}
}
