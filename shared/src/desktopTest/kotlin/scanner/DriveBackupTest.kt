package scanner

import kotlinx.coroutines.runBlocking
import scanner.model.*
import scanner.sync.*
import java.security.MessageDigest
import kotlin.test.*

class DriveBackupTest {
    private fun document(id:String="doc",original:String="source.image")=ScanDocument(id,"Receipt",42,listOf(ScanPage("page-$id",original,PageEdits(quarterTurns=1,filter=ScanFilter.Grayscale))))
    @Test fun archiveContainsOriginalsAndNonDestructiveEdits()=runBlocking<Unit>{
        val files=Files();val engine=PortableBackupEngine(files)
        val source=Library(listOf(document()),Preferences(appearance="Dark"))
        val path=engine.create(source,123)
        val manifest=engine.inspect(path)
        assertEquals(123,manifest.createdAt)
        assertEquals(source.documents,manifest.documents)
        assertEquals(setOf("manifest.json",manifest.assets.getValue("source.image").entry),files.archives.getValue(path).keys)
        assertEquals("test image bytes",files.archives.getValue(path).getValue(manifest.assets.getValue("source.image").entry).decodeToString())
    }
    @Test fun restoreKeepsExistingEditsAndLocalPreferences()=runBlocking<Unit>{
        val files=Files();val path=PortableBackupEngine(files).create(Library(listOf(document(),document("second","second.image"))),1)
        files.data.clear()
        val edited=document().copy(name="Edited here",pages=listOf(document().pages[0].copy(edits=PageEdits(brightness=.4f))))
        var saved=Library(listOf(edited),Preferences(appearance="Dark"))
        val count=PortableBackupEngine(files).restore(path,saved,{saved=it})
        assertEquals(1,count);assertEquals(edited,saved.documents.first())
        assertEquals("Dark",saved.preferences.appearance)
        assertNotEquals("second.image",saved.documents.last().pages.first().original)
        assertContentEquals("different image bytes".encodeToByteArray(),files.data.getValue(saved.documents.last().pages.first().original))
    }
    @Test fun damagedOriginalDoesNotCommitAndRemovesStagedFiles()=runBlocking<Unit>{
        val files=Files();val path=PortableBackupEngine(files).create(Library(listOf(document(),document("second","second.image"))),1)
        val manifest=PortableBackupEngine(files).inspect(path)
        files.data.clear()
        files.archives.getValue(path)[manifest.assets.getValue("second.image").entry]="tampered bytes".encodeToByteArray()
        var commitCalls=0
        assertFails { PortableBackupEngine(files).restore(path,Library(),{commitCalls++}) }
        assertEquals(0,commitCalls);assertTrue(files.data.isEmpty())
    }
    @Test fun failedMetadataCommitRemovesStagedFiles()=runBlocking<Unit>{
        val files=Files();val path=PortableBackupEngine(files).create(Library(listOf(document())),1)
        files.data.clear()
        assertFails { PortableBackupEngine(files).restore(path,Library(),{error("Disk full")}) }
        assertTrue(files.data.isEmpty())
    }
    @Test fun noDocumentsMeansNoPortableBackup()=runBlocking<Unit>{
        val files=Files();assertFails { PortableBackupEngine(files).create(Library(),1) };assertTrue(files.archives.isEmpty())
    }
    private class Files:DrivePlatform {
        val data=mutableMapOf("source.image" to "test image bytes".encodeToByteArray(),"second.image" to "different image bytes".encodeToByteArray())
        val archives=mutableMapOf<String,MutableMap<String,ByteArray>>()
        private var counter=0
        override val configured=false
        override fun readSettings():String?=null
        override fun writeSettings(value:String)=Unit
        override suspend fun accessToken(interactive:Boolean,email:String?):String=error("Offline tests must not request Google tokens")
        override fun disconnect()=Unit
        override suspend fun readOriginal(name:String)=data.getValue(name)
        override suspend fun storeOriginal(bytes:ByteArray)="restored-${++counter}.image".also{data[it]=bytes}
        override suspend fun removeOriginal(name:String){data.remove(name)}
        override fun sha256(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
        override suspend fun createArchive(manifest:String,entries:Map<String,String>):String="archive-${++counter}".also { path ->
            archives[path]=mutableMapOf("manifest.json" to manifest.encodeToByteArray()).apply { entries.forEach { (entry,original) -> put(entry,data.getValue(original)) } }
        }
        override suspend fun archiveEntry(path:String,entry:String,maxBytes:Int)=archives.getValue(path).getValue(entry).also{require(it.size<=maxBytes)}
        override suspend fun pickBackup():String?=null
        override suspend fun exportBackup(path:String,share:Boolean)=Unit
        override suspend fun newArchive():String=error("Only native network storage uses this")
        override suspend fun archiveSize(path:String)=archives.getValue(path).values.sumOf{it.size.toLong()}
        override suspend fun readArchiveChunk(path:String,offset:Long,size:Int):ByteArray=error("Only native network storage uses this")
        override suspend fun appendArchive(path:String,bytes:ByteArray)=error("Only native network storage uses this")
        override suspend fun removeArchive(path:String){archives.remove(path)}
    }
}
