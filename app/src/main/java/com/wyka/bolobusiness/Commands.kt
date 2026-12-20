package com.wyka.bolobusiness
import org.json.JSONObject
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class BusinessCommand(val action:String,val customer:String="",val phone:String="",val description:String="",val amount:String="",val deliveryDate:String="",val reply:String="")
object VoiceCommands {
 suspend fun parse(text:String, endpoint:String):Result<BusinessCommand> = withContext(Dispatchers.IO) {
  runCatching {
   val url=endpoint.trim()
   require(url.startsWith("https://")){"Configure an HTTPS command endpoint in Settings"}
   val request=Request.Builder().url(url).post(JSONObject().put("text",text).toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
   client.newCall(request).execute().use { response ->
    require(response.isSuccessful){"AI service returned ${response.code}"}
    val body=response.body?.string() ?: error("Empty response")
    require(body.length<8192){"Response too large"}
    val json=JSONObject(body)
    val cmd=BusinessCommand(json.optString("action").lowercase(),json.optString("customer").trim(),json.optString("phone").trim(),json.optString("description").trim(),json.optString("amount").trim(),json.optString("deliveryDate").trim(),json.optString("reply").trim())
    require(cmd.action in setOf("add_customer","add_order","add_payment","lookup","unknown")){"Unrecognized command"}
    require(cmd.customer.length<=100 && cmd.description.length<=300 && cmd.phone.length<=40 && cmd.deliveryDate.length<=50){"Invalid command length"}
    if(cmd.action in setOf("add_order","add_payment"))require(fils(cmd.amount)!=null){"Invalid amount"}
    if(cmd.action in setOf("add_customer","add_order","add_payment"))require(cmd.customer.isNotBlank()){"Missing customer"}
    if(cmd.action=="add_order")require(cmd.description.isNotBlank()){"Missing order description"}
    cmd
   }
  }
 }
 private val client=OkHttpClient.Builder().callTimeout(java.time.Duration.ofSeconds(25)).build()
}
