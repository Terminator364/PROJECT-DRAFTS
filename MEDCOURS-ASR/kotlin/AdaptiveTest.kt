package medcours.core
fun main() {
 val r=Resources(1983,false,36,2,true,false,0,true)
 check(asrPressure(r)==AsrPressure.ECONOMY)
 check(asrPressure(r.copy(thermal=0))==AsrPressure.NORMAL)
 check(asrPressure(r.copy(thermal=3))==AsrPressure.ECONOMY)
 check(asrPressure(r.copy(thermal=4))==AsrPressure.WAIT)
 check(asrPressure(r.copy(battery=12,charging=false))==AsrPressure.ECONOMY)
 check(asrPressure(r.copy(battery=3,charging=false))==AsrPressure.WAIT)
 check(asrPressure(r.copy(freeMiB=800,lowMemory=true))==AsrPressure.ECONOMY)
 check(asrPressure(r.copy(freeMiB=200))==AsrPressure.WAIT)
 check(asrPressure(r.copy(freeMiB=null,thermal=null,battery=null))==AsrPressure.ECONOMY)
 println("9 adaptive governor tests PASS")
}
