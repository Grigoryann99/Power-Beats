package com.powerbeats.feature.timeline

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.powerbeats.core.ui.theme.*

@Composable internal fun ClipQuickMenu(locked:Boolean,onDismiss:()->Unit,onAction:(String)->Unit) {
    val margin=with(LocalDensity.current){8.dp.roundToPx()}
    val position=remember(margin){object:PopupPositionProvider {
        override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize):IntOffset {
            val centre=(anchorBounds.left.coerceIn(0,windowSize.width)+anchorBounds.right.coerceIn(0,windowSize.width))/2
            val x=(centre-popupContentSize.width/2).coerceIn(margin,(windowSize.width-popupContentSize.width-margin).coerceAtLeast(margin))
            val above=anchorBounds.top-popupContentSize.height-margin
            val y=(if(above>=margin)above else anchorBounds.bottom+margin)
                .coerceIn(margin,(windowSize.height-popupContentSize.height-margin).coerceAtLeast(margin))
            return IntOffset(x,y)
        }
    }}
    Popup(popupPositionProvider=position,onDismissRequest=onDismiss,
        properties=PopupProperties(focusable=true,dismissOnBackPress=true,dismissOnClickOutside=true)) {
        Surface(shape=RoundedCornerShape(12.dp),color=PanelElevated,shadowElevation=8.dp) {
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                if(locked)Text("Track locked",color=TextPrimary, fontSize=10.sp,modifier=Modifier.padding(top=5.dp))
                Row(Modifier.padding(4.dp)) {
                    listOf("Curves","Split","Duplicate","Delete").forEach {action->
                        TextButton(onClick={onDismiss();onAction(action)},enabled=!locked,modifier=Modifier.width(64.dp).height(54.dp),contentPadding=PaddingValues(0.dp),
                            colors=ButtonDefaults.textButtonColors(contentColor=AccentAmber,disabledContentColor=TextDisabled)) {
                            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Icon(when(action){"Curves"->Icons.Default.ShowChart;"Split"->Icons.Default.ContentCut;"Duplicate"->Icons.Default.ContentCopy;else->Icons.Default.DeleteOutline},null,Modifier.size(20.dp))
                                Text(action,fontSize=10.sp,maxLines=1)
                            }
                        }
                    }
                }
            }
        }
    }
}
