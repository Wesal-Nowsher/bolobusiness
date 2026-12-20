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
import androidx.room.withTransaction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import android.net.Uri
import android.content.Context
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
 fun message(value:String){alert=value}
 var saving by mutableStateOf(false); private set
 suspend fun match(name:String):Long?=db.withTransaction{
  val dao=db.dao();val n=normalizedName(name)
  val matches=dao.allCustomers().filter{normalizedName(it.name)==n}.map{it.id}.toMutableSet()
  dao.alias(n)?.let{matches.add(it.customerId)}
  matches.singleOrNull()
 }
 fun backup(context:Context,uri:Uri,restore:Boolean){
  if(saving)return
  saving=true
  viewModelScope.launch {
   try{if(restore)Backup.restore(db,context,uri)else Backup.export(db,context,uri);alert=if(restore)"Records restored" else "Backup exported"}
   catch(e:Exception){alert=e.message?:"Backup operation failed"}finally{saving=false}
  }
 }
 fun save(cmd:BusinessCommand,selected:Long?,rememberAlias:Boolean,onDone:()->Unit){
  if(saving)return
  saving=true
  viewModelScope.launch {
   try{
    require(cmd.customer.isNotBlank()&&cmd.customer.length<=100&&cmd.phone.length<=40&&cmd.description.length<=300&&cmd.deliveryDate.length<=50){"Invalid record fields"}
    val dao=db.dao()
    db.withTransaction{
     val norm=normalizedName(cmd.customer)
     val matches=dao.allCustomers().filter{normalizedName(it.name)==norm}.map{it.id}.toMutableSet()
     dao.alias(norm)?.let{matches.add(it.customerId)}
     when(cmd.action){
      "add_customer" -> {
       val phone=cmd.phone.filter{it.isDigit()}
       require(matches.isEmpty()){"Customer or alias already exists"}
       require(phone.isBlank()||dao.allCustomers().none{it.phone.filter{ch->ch.isDigit()}==phone}){"Phone already exists"}
       dao.insertCustomer(Customer(name=cmd.customer.trim(),phone=cmd.phone.trim()))
      }
      "add_order","add_payment","add_alias" -> {
       val id=selected?:matches.singleOrNull()?:error("Select the existing customer or create one first")
       val c=dao.customer(id)?:error("Customer no longer exists")
       require(matches.isEmpty()||id in matches){"Name matches a different customer"}
       if(rememberAlias||cmd.action=="add_alias"){
        require(matches.isEmpty()||matches==setOf(id)){"Alias conflicts with another customer"}
        if(dao.alias(norm)==null&&normalizedName(c.name)!=norm)dao.insertAlias(Alias(norm,id))
       }
       if(cmd.action!="add_alias"){
        val amount=fils(cmd.amount)?.takeIf{it>0}?:error("Enter a positive BHD amount (up to 3 decimal places)")
        if(cmd.action=="add_order"){
         require(cmd.description.isNotBlank()){"Order description required"}
         dao.insertOrder(Order(customerId=id,description=cmd.description,totalFils=amount,deliveryDate=cmd.deliveryDate))
        }else dao.insertPayment(Payment(customerId=id,amountFils=amount,note=cmd.description))
       }
      }
      else->error("Unsupported action")
     }
    }
    alert="Saved locally";onDone()
   }catch(e:Exception){alert=e.message ?: "Save failed"}finally{saving=false}
  }
 }

}
class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:android.os.Bundle?){super.onCreate(savedInstanceState)
  val db=Room.databaseBuilder(applicationContext,BusinessDatabase::class.java,"bolo_business.db").addMigrations(migration1to2).build()
  val factory=object:ViewModelProvider.Factory{
   @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T=BusinessModel(db) as T
  }
  setContent { val model:BusinessModel=viewModel(factory=factory);MaterialTheme(colorScheme=darkColorScheme(primary=Color(0xFF8BD6AE),onPrimary=green,background=green,surface=panel,onSurface=Color.White)) { App(model) } }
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
 val tokenStore=remember { TokenStore(context) }
 var token by remember { mutableStateOf(tokenStore.read()) }
 var tokenDraft by remember { mutableStateOf("") }
 var selected by remember { mutableStateOf<Long?>(null) }
 var rememberAlias by remember { mutableStateOf(false) }
 var restoreConfirm by remember { mutableStateOf(false) }
 var backupConfirm by remember { mutableStateOf(false) }
 val exporter=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->if(uri!=null)model.backup(context,uri,false)}
 val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)model.backup(context,uri,true)}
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
  try{voice.launch(intent)}catch(_:Exception){model.message("Speech recognition unavailable. Type your command instead.")}
 }
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)speech() else model.message("Microphone permission denied. Type your command instead.")}
 val cs by model.customers.collectAsState()
 val os by model.orders.collectAsState()
 val ps by model.payments.collectAsState()
 val outstanding=cs.sumOf{c->(os.filter{it.customerId==c.id}.sumOf{it.totalFils}-ps.filter{it.customerId==c.id}.sumOf{it.amountFils}).coerceAtLeast(0)}
 val today=java.time.LocalDate.now()
 val todaysCash=ps.filter { java.time.Instant.ofEpochMilli(it.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()==today }.sumOf{it.amountFils}
 Column(Modifier.fillMaxSize().background(green).statusBarsPadding().navigationBarsPadding()){
  Row(Modifier.fillMaxWidth().padding(horizontal=22.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically){
   Text("Bolo Business",Modifier.weight(1f),fontSize=27.sp,color=Color.White,fontWeight=FontWeight.Bold)
   IconButton(onClick={tokenDraft=token;settings=true}){Icon(Icons.Default.Menu,contentDescription="Settings",tint=Color.White)}
  }
  if(tab=="Home"){
   Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=22.dp),horizontalAlignment=Alignment.CenterHorizontally){
    Spacer(Modifier.height(22.dp));Text("Good morning!",fontSize=23.sp,color=dim)
    Spacer(Modifier.height(24.dp))
    Row(horizontalArrangement=Arrangement.spacedBy(14.dp)){
     Stat("Today's receipts",money(todaysCash),Modifier.weight(1f))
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
    run {
     OutlinedTextField(value=transcript,onValueChange={transcript=it},modifier=Modifier.fillMaxWidth(),label={Text("Review recognized speech")},colors=OutlinedTextFieldDefaults.colors(focusedTextColor=Color.White,unfocusedTextColor=Color.White,focusedLabelColor=dim,unfocusedLabelColor=dim))
     Spacer(Modifier.height(10.dp))
     Button(onClick={scope.launch{
      busy=true
      VoiceCommands.parse(transcript,token).onSuccess{pending=it;selected=model.match(it.customer);rememberAlias=false}.onFailure{pending=BusinessCommand("unknown",reply=it.message ?: "AI failed")}
      busy=false
     }},enabled=!busy&&transcript.isNotBlank()&&!model.saving){Text(if(busy)"Understanding…" else "Understand command")}
    }

   }
  }else{
   Column(Modifier.weight(1f).padding(horizontal=22.dp)){
    Row(verticalAlignment=Alignment.CenterVertically){Text(tab,fontSize=24.sp,fontWeight=FontWeight.Bold,color=Color.White,modifier=Modifier.weight(1f));if(tab!="Reports")Button(onClick={selected=null;rememberAlias=false;pending=BusinessCommand(when(tab){"Customers"->"add_customer";"Orders"->"add_order";else->"add_payment"})}){Text("Add")}}
    Spacer(Modifier.height(12.dp))
    when(tab){
     "Customers" -> LazyColumn {items(cs){c->Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Record(c.name,c.phone+" • "+money(os.filter{it.customerId==c.id}.sumOf{it.totalFils}-ps.filter{it.customerId==c.id}.sumOf{it.amountFils}))};TextButton(onClick={selected=c.id;rememberAlias=true;pending=BusinessCommand("add_alias")}){Text("Alias")}}}}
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
  OutlinedTextField(value=tokenDraft,onValueChange={tokenDraft=it},label={Text("BOLO_TEST_TOKEN")},visualTransformation=PasswordVisualTransformation(),singleLine=true)
  Text("Gemini receives command text; Android speech services may process audio remotely.",fontSize=12.sp)
  TextButton(onClick={settings=false;backupConfirm=true},enabled=!model.saving){Text("Export backup")}
  TextButton(onClick={settings=false;restoreConfirm=true},enabled=!model.saving){Text("Restore backup")}
 }},confirmButton={TextButton(onClick={try{tokenStore.save(tokenDraft.trim());token=tokenDraft.trim();prefs.edit().putString("language",language).remove("endpoint").apply();settings=false}catch(e:Exception){settings=false;model.message(e.message?:"Could not save token")}}){Text("Save")}},dismissButton={TextButton(onClick={settings=false}){Text("Cancel")}})
 if(backupConfirm)AlertDialog(onDismissRequest={backupConfirm=false},title={Text("Export business backup?")},text={Text("The JSON file contains customer and financial information in plaintext. Store it privately. It does not contain the API token.")},confirmButton={TextButton(onClick={backupConfirm=false;exporter.launch("bolo-business-backup.json")}){Text("Export")}},dismissButton={TextButton(onClick={backupConfirm=false}){Text("Cancel")}})
 if(restoreConfirm)AlertDialog(onDismissRequest={restoreConfirm=false},title={Text("Replace all business records?")},text={Text("Restore replaces current customers, aliases, orders and payments. Export a backup first. Only select a trusted Bolo backup file.")},confirmButton={TextButton(onClick={restoreConfirm=false;importer.launch(arrayOf("application/json","text/plain","application/octet-stream"))}){Text("Choose backup")}},dismissButton={TextButton(onClick={restoreConfirm=false}){Text("Cancel")}})
 pending?.let{cmd->
  AlertDialog(onDismissRequest={if(!model.saving)pending=null},title={Text(when(cmd.action){"add_customer"->"New customer";"add_order"->"New order";"add_payment"->"Record payment";"add_alias"->"Add customer alias";"lookup"->"Customer balance";else->"Clarify command"})},text={
   Column(Modifier.heightIn(max=430.dp).verticalScroll(rememberScrollState())){
    if(cmd.action=="unknown"){Text(cmd.reply.ifBlank{"Please try a clearer command."})}
    else{
     OutlinedTextField(value=cmd.customer,onValueChange={pending=cmd.copy(customer=it);if(cmd.action!="add_alias")selected=null},label={Text(if(cmd.action=="add_alias")"Alternate name" else "Customer name")},singleLine=true)
     if(cmd.action=="add_customer")OutlinedTextField(value=cmd.phone,onValueChange={pending=cmd.copy(phone=it)},label={Text("Phone (optional)")},singleLine=true)
     else{
      Text("Select the correct customer",modifier=Modifier.padding(top=12.dp))
      if(cs.isEmpty())Text("Create a customer first.")
      cs.forEach{c->Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.clickable{selected=c.id;if(cmd.customer.isBlank()&&cmd.action!="add_alias")pending=cmd.copy(customer=c.name)}){RadioButton(selected=selected==c.id,onClick={selected=c.id;if(cmd.customer.isBlank()&&cmd.action!="add_alias")pending=cmd.copy(customer=c.name)});Text(c.name+" "+c.phone)}}
      if(cmd.action=="lookup"){
       selected?.let{id->Text("Balance: "+money(os.filter{it.customerId==id}.sumOf{it.totalFils}-ps.filter{it.customerId==id}.sumOf{it.amountFils}))}
      }else if(cmd.action!="add_alias"){
       Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=rememberAlias,onCheckedChange={rememberAlias=it});Text("Remember spoken name as alias")}
       OutlinedTextField(value=cmd.amount,onValueChange={pending=cmd.copy(amount=it)},label={Text("Amount in BHD")},singleLine=true)
       OutlinedTextField(value=cmd.description,onValueChange={pending=cmd.copy(description=it)},label={Text(if(cmd.action=="add_order")"Order description" else "Payment note")})
       if(cmd.action=="add_order")OutlinedTextField(value=cmd.deliveryDate,onValueChange={pending=cmd.copy(deliveryDate=it)},label={Text("Delivery date (optional)")})
      }
     }
    }
   }
  },confirmButton={if(cmd.action in listOf("add_customer","add_order","add_payment","add_alias"))Button(enabled=!model.saving,onClick={model.save(cmd,selected,rememberAlias){pending=null;transcript=""}}){Text(if(model.saving)"Saving…" else "Confirm & save")}else TextButton(onClick={pending=null}){Text("Done")}},dismissButton={TextButton(enabled=!model.saving,onClick={pending=null}){Text("Cancel")}})
 }
}
