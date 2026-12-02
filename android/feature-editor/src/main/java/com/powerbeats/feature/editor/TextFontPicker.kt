package com.powerbeats.feature.editor

import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.powerbeats.core.jni.TextAppearance
import com.powerbeats.core.jni.TextFonts
import com.powerbeats.core.media.TextFontRepository
import com.powerbeats.core.ui.theme.*
import kotlinx.coroutines.*

@Composable internal fun TextFontPickerButton(style:TextAppearance,onFont:(String)->Unit) {
    val context=LocalContext.current
    var opened by rememberSaveable {mutableStateOf(false)}
    var currentName by remember(style.font){mutableStateOf(TextFontRepository.options(context).firstOrNull {it.id==style.font}?.name?:"Missing font · import again")}
    OutlinedButton(onClick={opened=true},modifier=Modifier.fillMaxWidth()){Text("Font · $currentName")}
    if(opened)TextFontPicker(style,{opened=false}) {id,name->currentName=name;onFont(id);opened=false}
}

@Composable private fun TextFontPicker(style:TextAppearance,onClose:()->Unit,onSelect:(String,String)->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var fonts by remember {mutableStateOf(TextFontRepository.options(context))}
    var loading by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}
    var search by rememberSaveable {mutableStateOf("")}
    var category by rememberSaveable {mutableStateOf("All")}
    val categories=listOf("All","Modern","Serif","Display","Mono","Handwriting","Futuristic","Հայերեն","Imported")
    val activeCategory=category.takeIf {it in categories}?:"All"
    val visible=remember(fonts,search,activeCategory){fonts.filter {TextFonts.matches(it.id,it.name,activeCategory,search)}}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)scope.launch {
            loading=true
            try {
                val imported=runInterruptible(Dispatchers.IO){TextFontRepository.importFont(context,uri)}
                fonts=TextFontRepository.options(context);onSelect(imported.id,imported.name)
            }catch(cancelled:CancellationException){throw cancelled}
            catch(failure:Exception){error=failure.message?:"Cannot import this font"}
            finally {loading=false}
        }
    }
    AlertDialog(onDismissRequest={if(!loading)onClose()},title={Text("Fonts")},text={
        Column {
            if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedTextField(search,{search=it.take(80)},singleLine=true,label={Text("Search fonts")},modifier=Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                categories.forEach {name->FilterChip(activeCategory==name,{category=name},label={Text(name,fontSize=11.sp)})}
            }
            Text("${visible.size} fonts",fontSize=11.sp,color=TextSecondary)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max=390.dp)) {
                items(visible,key={it.id}){font->
                    val face=remember(font.id){TextFontRepository.resolve(context,TextAppearance(font=font.id,bold=false))}
                    Column(Modifier.fillMaxWidth().clickable(enabled=!loading){onSelect(font.id,font.name)}.padding(vertical=8.dp)) {
                        Text(font.name,color=if(font.id==style.font)BrandCyan else TextPrimary,fontSize=13.sp)
                        Canvas(Modifier.fillMaxWidth().height(37.dp)) {
                            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {typeface=face;textSize=23.sp.toPx();color=android.graphics.Color.WHITE}
                            val width=paint.measureText(font.name)
                            if(width>size.width)paint.textSize*=size.width/width
                            drawContext.canvas.nativeCanvas.drawText(font.name,0f,28.dp.toPx(),paint)
                        }
                        HorizontalDivider(color=PanelBorder)
                    }
                }
            }
        }
    },confirmButton={TextButton(onClick={picker.launch(arrayOf("font/*","application/x-font-ttf","application/x-font-opentype","application/vnd.ms-opentype","application/octet-stream"))},enabled=!loading){Text("Import TTF / OTF")}},
        dismissButton={TextButton(onClick=onClose,enabled=!loading){Text("Close")}})
    error?.let {message->AlertDialog(onDismissRequest={error=null},title={Text("Font import")},text={Text(message)},confirmButton={TextButton(onClick={error=null}){Text("OK")}})}
}
