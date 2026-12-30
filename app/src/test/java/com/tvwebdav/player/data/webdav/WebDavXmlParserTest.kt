package com.tvwebdav.player.data.webdav

import com.tvwebdav.player.domain.model.MediaType
import com.tvwebdav.player.domain.model.WebDavServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class WebDavXmlParserTest {

    @Test
    fun parsesMultistatusXmlExcludesSelfAndDecodesUtf8Names() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/dav/</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype><D:collection/></D:resourcetype>
                  </D:prop>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/%E7%94%B5%E5%BD%B1/</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype><D:collection/></D:resourcetype>
                    <D:getlastmodified>Mon, 20 Oct 2025 12:00:00 GMT</D:getlastmodified>
                  </D:prop>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/sample%204k.mkv</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype/>
                    <D:getcontentlength>4294967296</D:getcontentlength>
                    <D:getlastmodified>Tue, 21 Oct 2025 08:30:00 GMT</D:getlastmodified>
                    <D:getcontenttype>video/x-matroska</D:getcontenttype>
                  </D:prop>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/photo.jpg</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype/>
                    <D:getcontentlength>5242880</D:getcontentlength>
                    <D:getcontenttype>image/jpeg</D:getcontenttype>
                  </D:prop>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/readme.txt</D:href>
                <D:propstat>
                  <D:prop>
                    <D:resourcetype/>
                    <D:getcontentlength>128</D:getcontentlength>
                  </D:prop>
                </D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()

        val server = WebDavServer(id = 1, name = "NAS", baseUrl = "http://192.168.1.10:5244/dav")
        val items = WebDavXmlParser.parsePropfindResponse(
            inputStream = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)),
            server = server,
            requestedDirectoryPath = "/dav/"
        )

        // Excludes /dav/ itself and readme.txt (non-media)
        assertEquals(3, items.size)

        val folder = items[0]
        assertEquals("电影", folder.name)
        assertEquals(MediaType.FOLDER, folder.type)
        assertEquals("/dav/电影/", folder.path)

        val video = items[1]
        assertEquals("sample 4k.mkv", video.name)
        assertEquals(MediaType.VIDEO, video.type)
        assertEquals(4294967296L, video.sizeBytes)
        assertTrue(video.lastModifiedMillis > 0L)

        val image = items[2]
        assertEquals("photo.jpg", image.name)
        assertEquals(MediaType.IMAGE, image.type)
    }
}
