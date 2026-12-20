package de.yurtemre.sonora.shared.library

import kotlin.test.Test
import kotlin.test.assertEquals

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
