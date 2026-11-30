package pos.output

import pos.domain.*
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Instant
import java.util.concurrent.FutureTask
import javax.swing.JFileChooser
import javax.swing.JOptionPane
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

object QuotationOutputService {
    fun format(tenant:Tenant,quote:Quotation,now:Instant=Instant.now()):String = BusinessDocumentText.quotation(tenant,quote,now)
    fun exportPdf(tenant:Tenant,quote:Quotation):File?=PdfDocumentService.export(format(tenant,quote),PdfDocumentKind.QUOTATION)
    fun writeText(text:String,destination:Path,replaceExisting:Boolean=false):Path {
        require(!Files.exists(destination) || replaceExisting) {"Choose a new filename; this quotation file already exists."}
        val absolute=destination.toAbsolutePath();val temporary=Files.createTempFile(absolute.parent,".quotation-",".tmp")
        try {
            FileOutputStream(temporary.toFile()).use {it.write(text.toByteArray(Charsets.UTF_8));it.fd.sync()}
            if(replaceExisting) Files.move(temporary,absolute,ATOMIC_MOVE,REPLACE_EXISTING) else Files.move(temporary,absolute)
        } finally {Files.deleteIfExists(temporary)}
        return absolute
    }
    fun exportText(tenant:Tenant,quote:Quotation):File? {
        val text=format(tenant,quote)
        val chooser=JFileChooser().apply {dialogTitle="Save quotation text";selectedFile=File("quotation-${quote.id.takeLast(8)}-revision-${quote.version}.txt");fileFilter=FileNameExtensionFilter("Quotation text (*.txt)","txt")}
        if(onSwing {chooser.showSaveDialog(null)}!=JFileChooser.APPROVE_OPTION) return null
        val chosen=chooser.selectedFile;val file=if(chosen.name.endsWith(".txt",true)) chosen else File(chosen.parentFile,chosen.name+".txt")
        val replace=file.exists()
        if(replace && onSwing {JOptionPane.showConfirmDialog(null,"Replace ${file.name}?","Replace quotation text",JOptionPane.YES_NO_OPTION)}!=JOptionPane.YES_OPTION) return null
        return writeText(text,file.toPath(),replace).toFile()
    }
    private fun <T> onSwing(block:()->T):T {
        if(SwingUtilities.isEventDispatchThread()) return block()
        val task=FutureTask<T> {block()};SwingUtilities.invokeAndWait(task);return task.get()
    }
}
