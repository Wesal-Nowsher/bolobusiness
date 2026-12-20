package com.wyka.bolobusiness

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.room.Room
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

private val green=Color(0xFF142D25)
private val panel=Color(0xFF254438)
private val mint=Color(0xFF397D60)
private val dim=Color(0xFFC3D8CE)

class BusinessModel(private val db:BusinessDatabase):ViewModel() {
 val customers=db.dao().customers().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
 val orders=db.dao().orders().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
 val payments=db.dao().payments().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
 var alert by mutableStateOf(""); private set
 fun clearAlert(){alert=""}
 fun save(cmd:BusinessCommand) {
  viewModelScope.launch {
   try{
    val dao=db.dao()
    when(cmd.action){
     "add_customer" -> {require(dao.findCustomer(cmd.customer)==null){"Customer already exists"};dao.insertCustomer(Customer(name=cmd.customer,phone=cmd.phone))}
     "add_order" -> {val c=dao.findCustomer(cmd.customer) ?: error("Create customer first");dao.insertOrder(Order(customerId=c.id,description=cmd.description,totalFils=fils(cmd.amount)!!,deliveryDate=cmd.deliveryDate))}
     "add_payment" -> {val c=dao.findCustomer(cmd.customer) ?: error("Create customer first");dao.insertPayment(Payment(customerId=c.id,amountFils=fils(cmd.amount)!!,note=cmd.description))}
     else -> error("Unsupported save action")
    }
    alert="Saved locally"
   }catch(e:Exception){alert=e.message ?: "Save failed"}
  }
 }
}
class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:android.os.Bundle?){super.onCreate(savedInstanceState)
  val db=Room.databaseBuilder(applicationContext,BusinessDatabase::class.java,"bolo_business.db").build()
  val factory=object:ViewModelProvider.Factory{
   @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T=BusinessModel(db) as T
  }
  setContent { val model:BusinessModel=viewModel(factory=factory);MaterialTheme { App(model) } }
 }
}
@Composable private fun Stat(name:String,value:String,modifier:Modifier=Modifier){
 Column(modifier.background(panel,RoundedCornerShape(16.dp)).padding(16.dp)){
  Text(name,color=dim,fontSize=14.sp);Spacer(Modifier.height(12.dp))
  Text(value,color=Color.White,fontWeight=FontWeight.Bold,fontSize=21.sp)
 }
}
@Composable private fun Record(name:String,detail:String) {
 Column(Modifier.fillMaxWidth().padding(vertical=4.dp).background(panel,RoundedCornerShape(12.dp)).padding(14.dp)){
  Text(name,color=Color.White,fontWeight=FontWeight.Bold)
  if(detail.isNotBlank())Text(detail,color=dim,fontSize=13.sp)
 }
}
@Composable private fun App(model:BusinessModel){
 val context=androidx.compose.ui.platform.LocalContext.current
 val prefs=remember { context.getSharedPreferences("settings",0) }
 var endpoint by remember { mutableStateOf(prefs.getString("endpoint","") ?: "") }
 var language by remember { mutableStateOf(prefs.getString("language","en-US") ?: "en-US") }
 var settings by remember { mutableStateOf(false) }
 var tab by remember { mutableStateOf("Home") }
 var transcript by remember { mutableStateOf("") }
 var pending by remember { mutableStateOf<BusinessCommand?>(null) }
 var busy by remember { mutableStateOf(false) }
 val scope=rememberCoroutineScope()
 val voice=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){r->
  if(r.resultCode==android.app.Activity.RESULT_OK) transcript=r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
 }
 fun speech(){
  val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
   putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
   putExtra(RecognizerIntent.EXTRA_LANGUAGE,language)
   putExtra(RecognizerIntent.EXTRA_PROMPT,"Speak your business command")
  }
  try{voice.launch(intent)}catch(_:Exception){}
 }
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)speech()}
 val cs by model.customers.collectAsState()
 val os by model.orders.collectAsState()
 val ps by model.payments.collectAsState()
 val outstanding=(os.sumOf{it.totalFils}-ps.sumOf{it.amountFils}).coerceAtLeast(0)
 val today=java.time.LocalDate.now()
 val todaysCash=ps.filter { java.time.Instant.ofEpochMilli(it.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()==today }.sumOf{it.amountFils}
 Column(Modifier.fillMaxSize().background(green).statusBarsPadding().navigationBarsPadding()){
  Row(Modifier.fillMaxWidth().padding(horizontal=22.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically){
   Text("Bolo Business",Modifier.weight(1f),fontSize=27.sp,color=Color.White,fontWeight=FontWeight.Bold)
   IconButton(onClick={settings=true}){Icon(Icons.Default.Menu,contentDescription="Settings",tint=Color.White)}
  }
  if(tab=="Home"){
   Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=22.dp),horizontalAlignment=Alignment.CenterHorizontally){
    Spacer(Modifier.height(22.dp));Text("Good morning!",fontSize=23.sp,color=dim)
    Spacer(Modifier.height(24.dp))
    Row(horizontalArrangement=Arrangement.spacedBy(14.dp)){
     Stat("Today's sales",money(todaysCash),Modifier.weight(1f))
     Stat("Outstanding",money(outstanding),Modifier.weight(1f))
    }
    Spacer(Modifier.height(25.dp))
    Box(Modifier.size(150.dp).background(mint,CircleShape).clickable{
     if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)speech()
     else permission.launch(Manifest.permission.RECORD_AUDIO)
    },contentAlignment=Alignment.Center){Icon(Icons.Default.Mic,"Speak",Modifier.size(48.dp),tint=Color.White)}
    Spacer(Modifier.height(18.dp));Text("Tap to speak",fontWeight=FontWeight.Bold,fontSize=22.sp,color=Color.White)
    Spacer(Modifier.height(24.dp));Text("بولیں، باقی کام ہم کریں گے",fontSize=18.sp,color=dim)
    Spacer(Modifier.height(22.dp))
    if(transcript.isNotBlank()){
     OutlinedTextField(value=transcript,onValueChange={transcript=it},modifier=Modifier.fillMaxWidth(),label={Text("Review recognized speech")},colors=OutlinedTextFieldDefaults.colors(focusedTextColor=Color.White,unfocusedTextColor=Color.White,focusedLabelColor=dim,unfocusedLabelColor=dim))
     Spacer(Modifier.height(10.dp))
     Button(onClick={scope.launch{
      busy=true
      VoiceCommands.parse(transcript,endpoint).onSuccess{pending=it}.onFailure{pending=BusinessCommand("unknown",reply=it.message ?: "AI failed")}
      busy=false
     }},enabled=!busy){Text(if(busy)"Understanding…" else "Understand command")}
    }
    pending?.let { cmd ->
     Spacer(Modifier.height(12.dp))
     Column(Modifier.fillMaxWidth().background(panel,RoundedCornerShape(12.dp)).padding(16.dp)){
      Text("Review before saving",color=Color.White,fontWeight=FontWeight.Bold)
      listOf("Action" to cmd.action,"Customer" to cmd.customer,"Amount (BHD)" to cmd.amount,"Description" to cmd.description,"Delivery" to cmd.deliveryDate,"Message" to cmd.reply).filter{it.second.isNotBlank()}.forEach{(k,v)->Text("$k: $v",color=dim)}
      Row {
       if(cmd.action in listOf("add_customer","add_order","add_payment"))Button(onClick={model.save(cmd);pending=null}){Text("Confirm & save")}
       TextButton(onClick={pending=null}){Text("Cancel")}
      }
     }
    }
   }
  }else{
   Column(Modifier.weight(1f).padding(horizontal=22.dp)){
    Text(tab,fontSize=24.sp,fontWeight=FontWeight.Bold,color=Color.White)
    Spacer(Modifier.height(12.dp))
    when(tab){
     "Customers" -> LazyColumn {items(cs){Record(it.name,it.phone)}}
     "Orders" -> LazyColumn {items(os){o->Record("${cs.find{it.id==o.customerId}?.name ?: "Customer"} • ${money(o.totalFils)}",o.description)}}
     "Payments" -> LazyColumn {items(ps){p->Record(money(p.amountFils),cs.find{it.id==p.customerId}?.name ?: "Customer")}}
     "Reports" -> {Stat("Total orders",money(os.sumOf{it.totalFils}),Modifier.fillMaxWidth());Spacer(Modifier.height(10.dp));Stat("Payments",money(ps.sumOf{it.amountFils}),Modifier.fillMaxWidth());Spacer(Modifier.height(10.dp));Stat("Outstanding",money(outstanding),Modifier.fillMaxWidth())}
    }
   }
  }
  HorizontalDivider(color=dim.copy(alpha=.3f))
  Row(Modifier.fillMaxWidth().padding(vertical=10.dp)){
   listOf(Triple("Home",Icons.Default.Home,"Home"),Triple("Customers",Icons.Default.People,"Customers"),Triple("Orders",Icons.Default.ReceiptLong,"Orders"),Triple("Payments",Icons.Default.Wallet,"Payments"),Triple("Reports",Icons.Default.BarChart,"Reports")).forEach{(name,ic,label)->
    Column(Modifier.weight(1f).clickable{tab=name},horizontalAlignment=Alignment.CenterHorizontally){
     Icon(ic,label,tint=if(tab==name)Color.White else dim)
     Text(label,color=if(tab==name)Color.White else dim,fontSize=10.sp,maxLines=1)
    }
   }
  }
 }
 if(model.alert.isNotBlank())AlertDialog(onDismissRequest=model::clearAlert,confirmButton={TextButton(onClick=model::clearAlert){Text("OK")}},title={Text("Bolo Business")},text={Text(model.alert)})
 if(settings)AlertDialog(onDismissRequest={settings=false},title={Text("Voice settings")},text={Column {
  Text("Language")
  listOf("English" to "en-US","Urdu" to "ur-PK","Arabic" to "ar-BH").forEach{(name,code)->
   Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=language==code,onClick={language=code});Text(name)}
  }
  OutlinedTextField(value=endpoint,onValueChange={endpoint=it},label={Text("HTTPS AI parser URL")})
  Text("No API key stored in the APK. Speech services may send audio to the recognition provider.",fontSize=12.sp)
 }},confirmButton={TextButton(onClick={prefs.edit().putString("endpoint",endpoint).putString("language",language).apply();settings=false}){Text("Save")}},dismissButton={TextButton(onClick={settings=false}){Text("Cancel")}})
}
