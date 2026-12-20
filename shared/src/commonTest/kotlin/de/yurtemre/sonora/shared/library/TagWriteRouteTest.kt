package de.yurtemre.sonora.shared.library

import kotlin.test.Test
import kotlin.test.assertEquals

/** Folder-scanned songs (not in MediaStore) are editable directly, or after file access is granted (D-118). */
class TagWriteRouteTest {
    @Test fun indexedFilesUseMediaStore() {
        assertEquals(TagWriteRoute.MediaStore, TagWriteRoute.pick(indexed = true, writable = false, hasAccess = false))
        assertEquals(TagWriteRoute.MediaStore, TagWriteRoute.pick(indexed = true, writable = true, hasAccess = true))
    }

    @Test fun unindexedWritableFilesAreWrittenDirectly() {
        assertEquals(TagWriteRoute.DirectFile, TagWriteRoute.pick(indexed = false, writable = true, hasAccess = true))
    }

    @Test fun unindexedFilesWithoutAccessAskForAccessInsteadOfGivingUp() {
        assertEquals(TagWriteRoute.NeedsAccess, TagWriteRoute.pick(indexed = false, writable = false, hasAccess = false))
    }

    @Test fun onlyAFileThatStaysUnwritableWithAccessIsUnavailable() {
        assertEquals(TagWriteRoute.Unavailable, TagWriteRoute.pick(indexed = false, writable = false, hasAccess = true))
    }
}

/** The batch preview never shows a disabled "Save folder.jpg" when there is nothing to save (D-118). */
class PreviewActionTest {
    @Test fun nothingToWriteOffersClose() {
        assertEquals(BatchTagEdit.PreviewAction.Nothing, BatchTagEdit.previewAction(0, folderRequested = false, needAccess = 0))
    }

    @Test fun folderOnlyIsAWrite() {
        assertEquals(BatchTagEdit.PreviewAction.Write, BatchTagEdit.previewAction(0, folderRequested = true, needAccess = 0))
    }

    @Test fun filesToWriteAreAWrite() {
        assertEquals(BatchTagEdit.PreviewAction.Write, BatchTagEdit.previewAction(3, folderRequested = false, needAccess = 0))
    }

    @Test fun songsNeedingAccessAskForIt() {
        assertEquals(BatchTagEdit.PreviewAction.AskAccess, BatchTagEdit.previewAction(0, folderRequested = false, needAccess = 1))
        assertEquals(BatchTagEdit.PreviewAction.AskAccess, BatchTagEdit.previewAction(2, folderRequested = false, needAccess = 1))
    }
}
