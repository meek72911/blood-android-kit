import local.blood.sdk.diagnostic.MatrixLedger;
public class MatrixLedgerTest {
 public static void main(String[] args){
  MatrixLedger l=new MatrixLedger();
  if(l.put(0,"PASS","invalid",0)||l.put(161,"PASS","invalid",0)||l.put(1,"PENDING","invalid",0))throw new AssertionError();
  for(int i=1;i<=160;i++)if(!l.put(i,i<48?"PASS":i<=100?"SKIP":"NOT_IMPLEMENTED","fixed\nreason",1))throw new AssertionError();
  if(l.put(1,"FAIL","duplicate",2))throw new AssertionError();
  String r=l.report(true);
  if(l.completed()!=160||l.total("PASS")!=47||l.total("SKIP")!=53||l.total("NOT_IMPLEMENTED")!=60)throw new AssertionError();
  if(r.split("\n").length!=162||!r.contains("047 | PASS | Release camera preview")||!r.contains("113 | NOT_IMPLEMENTED | Photo selection and real image decode/metadata"))throw new AssertionError(r);
  if(r.contains("fixed\nreason"))throw new AssertionError();
  l.reset();l.fill(1,160,"SKIP","fixture");if(l.completed()!=160||l.total("SKIP")!=160)throw new AssertionError();
  System.out.println("160 numbered ledger states, exact counts, duplicate rejection, sanitization and all-missing fill PASS");
 }
}
