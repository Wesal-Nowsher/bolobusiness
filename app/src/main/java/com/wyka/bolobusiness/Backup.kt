package com.wyka.bolobusiness
import androidx.room.withTransaction
import org.json.*
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object Backup {
 private fun rows(a:JSONArray)= (0 until a.length()).map{a.getJSONObject(it)}
 private fun JSONObject.str(k:String,max:Int):String=getString(k).also{require(it.length<=max)}
 private fun JSONObject.id(k:String):Long=getLong(k).also{require(it>0)}
 private fun JSONObject.amount(k:String):Long=getLong(k).also{require(it in 1..10_000_000_000L)}
 suspend fun export(db:BusinessDatabase,context:Context,uri:Uri)=withContext(Dispatchers.IO){
  val json=db.withTransaction{
   val dao=db.dao()
   JSONObject().put("version",1)
    .put("customers",JSONArray(dao.allCustomers().map{JSONObject().put("id",it.id).put("name",it.name).put("phone",it.phone).put("createdAt",it.createdAt)}))
    .put("orders",JSONArray(dao.allOrders().map{JSONObject().put("id",it.id).put("customerId",it.customerId).put("description",it.description).put("totalFils",it.totalFils).put("deliveryDate",it.deliveryDate).put("status",it.status).put("createdAt",it.createdAt)}))
    .put("payments",JSONArray(dao.allPayments().map{JSONObject().put("id",it.id).put("customerId",it.customerId).put("amountFils",it.amountFils).put("note",it.note).put("createdAt",it.createdAt)}))
    .put("memories",JSONArray(dao.allMemories().map{JSONObject().put("id",it.id).put("history",it.history).put("summary",it.summary).put("question",it.question).put("state",it.state).put("createdAt",it.createdAt)}))
    .put("aliases",JSONArray(dao.allAliases().map{JSONObject().put("normalized",it.normalized).put("customerId",it.customerId)}))
  }
  val stream=context.contentResolver.openOutputStream(uri,"wt")?:error("Cannot open backup file")
  stream.use{it.write(json.toString().toByteArray(Charsets.UTF_8))}
 }
 suspend fun restore(db:BusinessDatabase,context:Context,uri:Uri)=withContext(Dispatchers.IO){
  val input=context.contentResolver.openInputStream(uri)?:error("Cannot read backup")
  val bytes=input.use{ val out=java.io.ByteArrayOutputStream();val buf=ByteArray(8192);var n=it.read(buf);while(n!=-1){require(out.size()+n<=20_000_000){"Backup too large"};out.write(buf,0,n);n=it.read(buf)};out.toByteArray()}
  val json=JSONObject(String(bytes,Charsets.UTF_8));require(json.getInt("version")==1){"Unsupported backup format"}
  val cs=rows(json.getJSONArray("customers")).map{Customer(it.id("id"),it.str("name",100).also{n->require(n.isNotBlank())},it.str("phone",40),it.id("createdAt"))}
  val os=rows(json.getJSONArray("orders")).map{Order(it.id("id"),it.id("customerId"),it.str("description",300).also{d->require(d.isNotBlank())},it.amount("totalFils"),it.str("deliveryDate",50),it.str("status",30),it.id("createdAt"))}
  val ps=rows(json.getJSONArray("payments")).map{Payment(it.id("id"),it.id("customerId"),it.amount("amountFils"),it.str("note",300),it.id("createdAt"))}
  val aliases=rows(json.getJSONArray("aliases")).map{Alias(it.str("normalized",100).also{n->require(n.isNotBlank()&&normalizedName(n)==n)},it.id("customerId"))}
  val memories=rows(json.optJSONArray("memories")?:JSONArray()).map{BusinessMemory(it.id("id"),it.str("history",24000),it.str("summary",1800),it.str("question",700),it.str("state",20).also{s->require(s in setOf("pending","complete","paused"))},it.id("createdAt"))}
  require(memories.map{it.id}.distinct().size==memories.size && memories.count{it.state=="pending"}<=1){"Invalid memories"}
  val ids=cs.map{it.id}.toSet()
  require(ids.size==cs.size && os.map{it.id}.distinct().size==os.size && ps.map{it.id}.distinct().size==ps.size && aliases.map{it.normalized}.distinct().size==aliases.size){"Duplicate backup IDs"}
  require(os.all{it.customerId in ids}&&ps.all{it.customerId in ids}&&aliases.all{it.customerId in ids}){"Invalid customer references"}
  db.withTransaction{
   val dao=db.dao()
   dao.clearMemories();dao.clearPayments();dao.clearOrders();dao.clearAliases();dao.clearCustomers()
   cs.forEach{dao.insertCustomer(it)};os.forEach{dao.insertOrder(it)};ps.forEach{dao.insertPayment(it)};aliases.forEach{dao.insertAlias(it)};memories.forEach{dao.insertMemory(it)}
  }
 }
}
