package com.coffeelabs.monitor.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coffeelabs.monitor.assistant.Sheet
import com.coffeelabs.monitor.data.SiteReport.Style

/**
 * 1.57.0: folha de relatório dentro da conversa, com o mesmo desenho do PDF (título, subtítulo, seções com
 * linha, itens com marcador, vermelho para perigo, âmbar para atenção, nota miúda e rodapé). É só uma view:
 * não grava imagem nem arquivo, a folha fica no Hélio. Parte separada da conversa (lição da 1.53.1).
 */
@Composable
fun SheetBlock(sheet: Sheet, description: String) {
    val paper = Color(0xFFFBFAF7)
    val ink = Color(0xFF14141A)
    val body = Color(0xFF1E1E24)
    val gray = Color(0xFF5A5A64)
    val bad = Color(0xFFB02020)
    val warn = Color(0xFFA06000)
    val rule = Color(0xFFDAD8D2)
    val shape = RoundedCornerShape(6.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = description }
            .shadow(8.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .background(paper)
            .border(1.dp, rule, shape)
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        sheet.lines.forEachIndexed { i, line ->
            when (line.style) {
                Style.TITLE -> Text(line.text, style = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Bold, color = ink, lineHeight = 23.sp))
                Style.SUB -> {
                    Spacer(Modifier.height(3.dp))
                    Text(line.text, style = TextStyle(fontSize = 11.sp, color = gray, lineHeight = 14.sp))
                }
                Style.H -> {
                    Spacer(Modifier.height(if (i == 0) 0.dp else 12.dp))
                    Text(line.text, style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, color = ink))
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(rule))
                    Spacer(Modifier.height(2.dp))
                }
                Style.P -> {
                    Spacer(Modifier.height(4.dp))
                    Text(line.text, style = TextStyle(fontSize = 13.sp, color = body, lineHeight = 17.sp))
                }
                Style.ITEM, Style.BAD, Style.WARN -> {
                    val color = when (line.style) { Style.BAD -> bad; Style.WARN -> warn; else -> body }
                    val weight = if (line.style == Style.BAD) FontWeight.Bold else FontWeight.Normal
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Top) {
                        Text("•", style = TextStyle(fontSize = 13.sp, color = color, fontWeight = weight, lineHeight = 17.sp))
                        Spacer(Modifier.width(6.dp))
                        Text(line.text, style = TextStyle(fontSize = 13.sp, color = color, fontWeight = weight, lineHeight = 17.sp))
                    }
                }
                Style.SMALL -> {
                    Spacer(Modifier.height(12.dp))
                    Text(line.text, style = TextStyle(fontSize = 10.5.sp, color = gray, lineHeight = 13.sp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(rule))
        Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(sheet.footer, style = TextStyle(fontSize = 9.sp, color = Color.Gray))
            Text("1/1", style = TextStyle(fontSize = 9.sp, color = Color.Gray))
        }
    }
}
