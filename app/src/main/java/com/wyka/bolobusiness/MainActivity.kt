package com.wyka.bolobusiness

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.os.Bundle
import androidx.compose.animation.core.*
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
 val memories=db.dao().memories().stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),emptyList())
 suspend fun activeMemory()=db.dao().pendingMemory()
 suspend fun recallContext():String{
  val entries=db.dao().allMemories().take(30).map{m->
   val original=runCatching{org.json.JSONObject(m.history.substringBefore("\n")).optString("user")}.getOrDefault("")
   org.json.JSONObject().put("state",m.state).put("summary",m.summary).put("original",original.take(500)).toString()
  }
  return "Saved business memory entries (read-only):\n"+entries.joinToString("\n").take(23000)
 }
 fun pauseMemory(){if(saving)return;viewModelScope.launch{db.withTransaction{val dao=db.dao();dao.pendingMemory()?.let{dao.updateMemory(it.copy(state="paused"))}}}}
 fun resumeMemory(id:Long){if(saving)return;viewModelScope.launch{db.withTransaction{val dao=db.dao();dao.pendingMemory()?.let{dao.updateMemory(it.copy(state="paused"))};dao.allMemories().firstOrNull{it.id==id&&it.state=="paused"}?.let{dao.updateMemory(it.copy(state="pending"))}}}}
 suspend fun remember(text:String,prior:BusinessMemory?,data:org.json.JSONObject):Pair<String,Boolean> = db.withTransaction{
  val dao=db.dao()
  require(dao.pendingMemory()?.id==prior?.id){"Conversation changed. Please try again."}
  val kind=data.optString("kind")
  fun field(name:String)=data.optString(name).trim()
  var question=field("question")
  var summary=field("summary").ifBlank{ prior?.summary?.ifBlank{text.take(700)}?:text.take(700) }
  val total=fils(field("total"))?.takeIf{it>0}
  val received=fils(field("received"))
  val service=field("service")
  val buyer=field("agreedWith")
  val payer=field("receivedFrom")
  val future=field("remainingFrom")
  val currency=field("currency").uppercase(java.util.Locale.ROOT)
  val due=field("dueDate")
  // Never create a financial entry without validated facts, regardless of model confidence.
  if(kind=="deal"){
   val missing=when{
    service.isBlank()||service.length>300->"What service or item was agreed?"
    buyer.isBlank()||buyer.length>100->"Who did you agree the deal with?"
    total==null->"What was the total agreed amount?"
    received==null->"How much did you actually receive? Say zero if nothing was received."
    received>total->"The received amount exceeds the agreed total. What are the correct amounts?"
    received>0&&(payer.isBlank()||payer.length>100)->"Who paid the amount you received?"
    !currency.matches(Regex("[A-Z]{3}"))->"What currency are these amounts in?"
    due.isNotBlank()&&runCatching{java.time.LocalDate.parse(due)}.isFailure->"What is the full payment due date?"
    else->""
   }
   if(question.isBlank())question=missing
  }
  if(kind=="clarify"||kind=="command")question=question.ifBlank{field("reply").ifBlank{"Could you clarify the missing detail, or pause this conversation to start another?"}}
  val recorded=question.isBlank()&&(kind=="deal"||kind=="note")
  var response=question
  if(recorded&&kind=="deal"){
   val agreed=checkNotNull(total);val paid=checkNotNull(received)
   summary=("Service: "+service+"; agreed with "+buyer+"; total "+field("total")+" "+currency+
    "; received "+field("received")+" "+currency+(if(paid>0)" from "+payer else "")+
    "; remaining "+java.math.BigDecimal.valueOf(agreed-paid,3).stripTrailingZeros().toPlainString()+" "+currency+
    (if(future.isNotBlank())" expected from "+future.take(100) else "")+(if(due.isNotBlank())" on "+due else "")+"; "+summary).take(1800)
   if(currency=="BHD"){
    val norm=normalizedName(buyer);require(norm.isNotBlank()){"Invalid customer name"}
    val matches=dao.allCustomers().filter{normalizedName(it.name)==norm}.map{it.id}.toMutableSet()
    dao.alias(norm)?.let{matches.add(it.customerId)}
    require(matches.size<=1){"Several customers match; provide their exact saved name."}
    val id=matches.singleOrNull()?:dao.insertCustomer(Customer(name=buyer))
    dao.insertOrder(Order(customerId=id,description=service,totalFils=agreed))
    if(paid>0)dao.insertPayment(Payment(customerId=id,amountFils=paid,note=("Received from "+payer+" for "+service).take(300)))
    response="Saved: "+money(agreed)+" deal, "+money(paid)+" received, "+money(agreed-paid)+" outstanding."
   }else response="Saved in business memory. "+currency+" amounts are not posted to the BHD ledger."
  }else if(recorded)response="Remembered: "+summary
  val turn=org.json.JSONObject().put("user",text).put("question",question).put("facts",data).toString()
  val history=listOfNotNull(prior?.history,turn).filter{it.isNotBlank()}.joinToString("\n")
  require(history.length<=24000){"Conversation is too long. Pause it and start a new conversation."}
  val memory=(prior?:BusinessMemory(history="")).copy(history=history,summary=summary,question=question,state=if(recorded)"complete" else "pending")
  if(prior==null)dao.insertMemory(memory)else dao.updateMemory(memory)
  response to recorded
 }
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
 suspend fun balance(id:Long):Long=db.withTransaction{
  val dao=db.dao()
  dao.allOrders().filter{it.customerId==id}.sumOf{it.totalFils}-dao.allPayments().filter{it.customerId==id}.sumOf{it.amountFils}
 }
 fun backup(context:Context,uri:Uri,restore:Boolean){
  if(saving)return
  saving=true
  viewModelScope.launch {
   try{if(restore)Backup.restore(db,context,uri)else Backup.export(db,context,uri);alert=if(restore)"Records restored" else "Backup exported"}
   catch(e:Exception){alert=e.message?:"Backup operation failed"}finally{saving=false}
  }
 }
 fun save(cmd:BusinessCommand,selected:Long?,rememberAlias:Boolean,autoMessage:((String,Boolean)->Unit)?=null,onDone:()->Unit){
  if(saving)return
  saving=true
  viewModelScope.launch {
   try{
    var createdCustomer=false
    require(cmd.customer.isNotBlank()&&cmd.customer.length<=100&&cmd.phone.length<=40&&cmd.description.length<=300&&cmd.deliveryDate.length<=50){"Invalid record fields"}
    val dao=db.dao()
    db.withTransaction{
     val norm=normalizedName(cmd.customer)
     require(norm.isNotBlank()){"Customer name is required"}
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
       val id=selected?:matches.singleOrNull()?:run {
        require(autoMessage!=null&&cmd.action!="add_alias"){"Select the existing customer or create one first"}
        require(matches.isEmpty()){"Several customers match. Say their exact saved name or alias."}
        val phone=cmd.phone.filter{it.isDigit()}
        require(phone.isBlank()||dao.allCustomers().none{it.phone.filter{ch->ch.isDigit()}==phone}){"Phone belongs to an existing customer. Use their saved name."}
        createdCustomer=true
        dao.insertCustomer(Customer(name=cmd.customer.trim(),phone=cmd.phone.trim()))
       }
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
    val saved=when(cmd.action){
     "add_customer"->"Customer ${cmd.customer} added."
     "add_order"->"${money(fils(cmd.amount)!!)} added to ${cmd.customer}'s account."
     "add_payment"->"${money(fils(cmd.amount)!!)} payment recorded for ${cmd.customer}."
     else->"Saved locally."
    }
    if(autoMessage!=null)autoMessage(if(createdCustomer)"New customer created. $saved" else saved,true) else alert="Saved locally"
    onDone()
   }catch(e:Exception){val errorText=e.message ?: "Save failed";if(autoMessage!=null)autoMessage(errorText,false)else alert=errorText}finally{saving=false}
  }
 }

}
class MainActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:android.os.Bundle?){super.onCreate(savedInstanceState)
  val db=Room.databaseBuilder(applicationContext,BusinessDatabase::class.java,"bolo_business.db").addMigrations(migration1to2,migration2to3).build()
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
 var speechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
 var listening by remember { mutableStateOf(false) }
 var transcribing by remember { mutableStateOf(false) }
 var voiceStatus by remember { mutableStateOf("") }
 var voiceSuccess by remember { mutableStateOf(false) }
 val memories by model.memories.collectAsState()
 val currentMemory=memories.firstOrNull{it.state=="pending"}
 var speakQuestions by remember { mutableStateOf(prefs.getBoolean("speakQuestions",true)) }
 var speechReady by remember { mutableStateOf(false) }
 val tts=remember { android.speech.tts.TextToSpeech(context.applicationContext){status->speechReady=status==android.speech.tts.TextToSpeech.SUCCESS} }
 DisposableEffect(tts){onDispose{tts.stop();tts.shutdown()}}
 LaunchedEffect(currentMemory?.id,currentMemory?.question,speechReady,speakQuestions){
  val q=currentMemory?.question.orEmpty()
  if(speakQuestions&&speechReady&&q.isNotBlank()){
   val locale=if(q.any{it in '\u0600'..'\u06ff'})java.util.Locale.forLanguageTag(if(language=="ar-BH")"ar" else "ur") else java.util.Locale.forLanguageTag(if(language=="ur-PK")"ur-PK" else "en-US")
   if(tts.setLanguage(locale)>=0)tts.speak(q,android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"bolo-question")
  }
 }
 var submittedText by remember { mutableStateOf("") }
 fun showStatus(text:String,success:Boolean=false){voiceStatus=text;voiceSuccess=success}
 fun process(commandText:String){
  if(busy||model.saving||commandText.isBlank())return
  busy=true;submittedText=commandText;showStatus("Understanding your command…")
  scope.launch{
   try{
    val prior=model.activeMemory()
    val data=VoiceCommands.conversation(commandText,prior?.history.orEmpty(),token)
    if(data.optString("kind")=="recall"&&prior==null){
     val recalled=VoiceCommands.conversation(commandText,model.recallContext(),token)
     require(recalled.optString("kind")=="recall"){"Please ask what you want to remember."}
     showStatus(recalled.optString("reply").ifBlank{"I could not find that in recent business memory."},true)
     return@launch
    }
    if(data.optString("kind")!="command"||prior!=null){
     val (message,ok)=model.remember(commandText,prior,data)
     showStatus(message,ok)
     transcript="";submittedText=""
     return@launch
    }
    val cmd=VoiceCommands.command(data)
    when(cmd.action){
     "unknown"->showStatus(cmd.reply.ifBlank{"Please say the customer, amount and what to do."})
     "lookup"->{
      val id=model.match(cmd.customer)
      if(id==null)showStatus("Customer not found. Use their saved name or add an alias.")
      else {val balance=model.balance(id);showStatus("${cmd.customer}: ${money(kotlin.math.abs(balance))} "+if(balance<0)"credit" else "outstanding",true)}
     }
     "add_customer"->model.save(cmd,null,false,autoMessage={msg,ok->showStatus(msg,ok);if(!ok)submittedText=""}){}
     "add_order","add_payment"->{
      model.save(cmd,null,false,autoMessage={msg,ok->showStatus(msg,ok);if(!ok)submittedText=""}){}
     }
    }
   }catch(e:Exception){submittedText="";showStatus(e.message?:"Could not understand command. Try again.")}
   finally{busy=false}
  }
 }
 val latestProcess by rememberUpdatedState<(String)->Unit>({process(it)})
 fun closeSpeech(){
  val active=speechRecognizer
  speechRecognizer=null;listening=false;transcribing=false
  active?.cancel();active?.destroy()
 }
 val lifecycleOwner=androidx.lifecycle.compose.LocalLifecycleOwner.current
 DisposableEffect(lifecycleOwner){
  val observer=androidx.lifecycle.LifecycleEventObserver{_,event->if(event==androidx.lifecycle.Lifecycle.Event.ON_STOP)closeSpeech()}
  lifecycleOwner.lifecycle.addObserver(observer)
  onDispose{lifecycleOwner.lifecycle.removeObserver(observer);closeSpeech()}
 }
 fun speech(){
  if(busy||model.saving||speechRecognizer!=null)return
  if(!SpeechRecognizer.isRecognitionAvailable(context)){showStatus("Speech recognition unavailable. Type your command instead.");return}
  tts.stop();transcript="";submittedText="";showStatus("Listening…")
  try{
   val recognizer=SpeechRecognizer.createSpeechRecognizer(context)
   speechRecognizer=recognizer;listening=true;transcribing=false
   recognizer.setRecognitionListener(object:RecognitionListener{
    private fun active()=speechRecognizer===recognizer
    private fun finish(){if(active()){speechRecognizer=null;listening=false;transcribing=false;recognizer.destroy()}}
    override fun onReadyForSpeech(params:Bundle?){}
    override fun onBeginningOfSpeech(){}
    override fun onRmsChanged(rmsdB:Float){}
    override fun onBufferReceived(buffer:ByteArray?){}
    override fun onEndOfSpeech(){if(active()){transcribing=true;showStatus("Transcribing…")}}
    override fun onError(error:Int){
     if(!active())return
     finish()
     showStatus(when(error){SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT->"No speech recognized. Tap to try again.";SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS->"Microphone permission is required.";SpeechRecognizer.ERROR_NETWORK,SpeechRecognizer.ERROR_NETWORK_TIMEOUT->"Speech service network error. Try again or type.";else->"Speech recognition failed. Try again or type."})
    }
    override fun onResults(results:Bundle?){
     if(!active())return
     val spoken=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
     finish()
     transcript=spoken
     if(spoken.isBlank())showStatus("No speech recognized. Try again.")else latestProcess(spoken)
    }
    override fun onPartialResults(partialResults:Bundle?){
     if(active())partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let{transcript=it}
    }
    override fun onEvent(eventType:Int,params:Bundle?){}
   })
   recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply{
    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    putExtra(RecognizerIntent.EXTRA_LANGUAGE,language)
    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1)
    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,2500L)
    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,1500L)
   })
  }catch(e:Exception){closeSpeech();showStatus("Speech recognition unavailable. Type your command instead.")}
 }
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)speech()else showStatus("Microphone permission denied. Type your command instead.")}
 val cs by model.customers.collectAsState()
 val os by model.orders.collectAsState()
 val ps by model.payments.collectAsState()
 val outstanding=cs.sumOf{c->(os.filter{it.customerId==c.id}.sumOf{it.totalFils}-ps.filter{it.customerId==c.id}.sumOf{it.amountFils}).coerceAtLeast(0)}
 val today=java.time.LocalDate.now()
 val todaysCash=ps.filter { java.time.Instant.ofEpochMilli(it.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()==today }.sumOf{it.amountFils}
 Column(Modifier.fillMaxSize().background(green).statusBarsPadding().navigationBarsPadding()){
  Row(Modifier.fillMaxWidth().padding(horizontal=22.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically){
   Text("Bolo Business",Modifier.weight(1f),fontSize=27.sp,color=Color.White,fontWeight=FontWeight.Bold)
   IconButton(onClick={closeSpeech();tokenDraft=token;settings=true}){Icon(Icons.Default.Menu,contentDescription="Settings",tint=Color.White)}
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
    val pulse=rememberInfiniteTransition(label="mic pulse")
    val pulseSize by pulse.animateFloat(0.76f,1f,infiniteRepeatable(tween(850),RepeatMode.Reverse),label="pulse")
    Box(Modifier.size(180.dp),contentAlignment=Alignment.Center){
     if(listening)Box(Modifier.size((180*pulseSize).dp).background(Color(0xFF5FBF8E).copy(alpha=.25f),CircleShape))
     Box(Modifier.size(150.dp).background(if(listening)Color(0xFF449B70)else mint,CircleShape).clickable(enabled=!busy&&!model.saving&&!transcribing){
      if(listening){transcribing=true;showStatus("Transcribing…");speechRecognizer?.stopListening()}
      else if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)speech()
      else permission.launch(Manifest.permission.RECORD_AUDIO)
     },contentAlignment=Alignment.Center){
      if(busy||model.saving||transcribing)CircularProgressIndicator(Modifier.size(42.dp),color=Color.White,strokeWidth=3.dp)
      else Icon(if(listening)Icons.Default.Stop else Icons.Default.Mic,if(listening)"Finish speaking" else "Speak",Modifier.size(48.dp),tint=Color.White)
     }
    }
    Spacer(Modifier.height(10.dp));Text(when{transcribing->"Transcribing…";listening->"Listening…";busy->"Understanding…";model.saving->"Saving…";else->"Tap to speak"},fontWeight=FontWeight.Bold,fontSize=22.sp,color=Color.White)
    if(listening&&!transcribing)Text("Tap again to finish",fontSize=13.sp,color=dim)
    if(listening)TextButton(onClick={closeSpeech();showStatus("Listening cancelled.")}){Text("Cancel")}
    currentMemory?.let{m->
     Record("Bolo is listening to your story",m.question.ifBlank{"Continue speaking to finish this record."})
     TextButton(onClick={model.pauseMemory();showStatus("Conversation saved for later.");transcript="";submittedText=""},enabled=!busy&&!model.saving){Text("Start another conversation")}
    }
    Spacer(Modifier.height(16.dp));Text("بولیں، باقی کام ہم کریں گے",fontSize=18.sp,color=dim)
    if(voiceStatus.isNotBlank()){
     Spacer(Modifier.height(16.dp))
     Row(Modifier.fillMaxWidth().background(panel,RoundedCornerShape(14.dp)).padding(14.dp),verticalAlignment=Alignment.CenterVertically){
      Icon(if(voiceSuccess)Icons.Default.CheckCircle else Icons.Default.Info,null,tint=if(voiceSuccess)Color(0xFF8BD6AE)else dim)
      Spacer(Modifier.width(10.dp));Text(voiceStatus,color=Color.White,fontSize=15.sp,modifier=Modifier.weight(1f))
     }
    }
    Spacer(Modifier.height(16.dp))
    OutlinedTextField(value=transcript,onValueChange={transcript=it},enabled=!listening&&!busy&&!model.saving,modifier=Modifier.fillMaxWidth(),label={Text("Speak or type a command")},colors=OutlinedTextFieldDefaults.colors(focusedTextColor=Color.White,unfocusedTextColor=Color.White,focusedLabelColor=dim,unfocusedLabelColor=dim))
    Spacer(Modifier.height(10.dp))
    Button(onClick={process(transcript)},enabled=!listening&&!busy&&transcript.isNotBlank()&&transcript!=submittedText&&!model.saving){Text(if(currentMemory!=null)"Answer Bolo" else "Send")}
    if(memories.isNotEmpty()){
     Spacer(Modifier.height(20.dp));Text("Business memory",color=Color.White,fontSize=20.sp,fontWeight=FontWeight.Bold,modifier=Modifier.fillMaxWidth())
     memories.filter{it.state!="pending"}.take(20).forEach{m->
      val original=runCatching{org.json.JSONObject(m.history.substringBefore("\n")).optString("user")}.getOrDefault("")
      Record(if(m.state=="paused")"Unfinished conversation" else "Remembered",m.summary+(if(original.isNotBlank())"\nYou said: "+original else ""))
      if(m.state=="paused")TextButton(onClick={model.resumeMemory(m.id);showStatus(m.question);transcript="";submittedText=""},enabled=!busy&&!model.saving){Text("Continue conversation")}
     }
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
    Column(Modifier.weight(1f).clickable{if(name!="Home")closeSpeech();tab=name},horizontalAlignment=Alignment.CenterHorizontally){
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
  Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=speakQuestions,onCheckedChange={speakQuestions=it;prefs.edit().putBoolean("speakQuestions",it).apply();if(!it)tts.stop()});Text("Speak follow-up questions")}
  Text("Gemini receives command text; Android speech services may process audio remotely.",fontSize=12.sp)
  TextButton(onClick={settings=false;backupConfirm=true},enabled=!model.saving){Text("Export backup")}
  TextButton(onClick={settings=false;restoreConfirm=true},enabled=!model.saving){Text("Restore backup")}
 }},confirmButton={TextButton(onClick={try{tokenStore.save(tokenDraft.trim());token=tokenDraft.trim();prefs.edit().putString("language",language).remove("endpoint").apply();settings=false}catch(e:Exception){settings=false;model.message(e.message?:"Could not save token")}}){Text("Save")}},dismissButton={TextButton(onClick={settings=false}){Text("Cancel")}})
 if(backupConfirm)AlertDialog(onDismissRequest={backupConfirm=false},title={Text("Export business backup?")},text={Text("The JSON file contains customer and financial information in plaintext. Store it privately. It does not contain the API token.")},confirmButton={TextButton(onClick={backupConfirm=false;exporter.launch("bolo-business-backup.json")}){Text("Export")}},dismissButton={TextButton(onClick={backupConfirm=false}){Text("Cancel")}})
 if(restoreConfirm)AlertDialog(onDismissRequest={restoreConfirm=false},title={Text("Replace all business records?")},text={Text("Restore replaces current customers, aliases, orders, payments and business memory. Export a backup first. Only select a trusted Bolo backup file.")},confirmButton={TextButton(onClick={restoreConfirm=false;importer.launch(arrayOf("application/json","text/plain","application/octet-stream"))}){Text("Choose backup")}},dismissButton={TextButton(onClick={restoreConfirm=false}){Text("Cancel")}})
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
