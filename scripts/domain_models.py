#!/usr/bin/env python3
"""Build explicit finite distributed-lab models. No observed subject responses are used as oracles."""
from pathlib import Path
import hashlib,json
ROOT=Path(__file__).resolve().parents[1]
def canonical(x):return json.dumps(x,ensure_ascii=False,sort_keys=True,separators=(',',':'))
def digest(x):return hashlib.sha256(canonical(x).encode()).hexdigest()
def L(x):return {'literal':x}
def V(x):return {'var':'/'+x}
def P(x):return {'param':x}
def O(op,*args):return {'op':op,'args':list(args)}
def eq(name,value):return O('eq',V(name),L(value))
def both(*xs):
 if not xs:return L(True)
 r=xs[0]
 for x in xs[1:]:r=O('and',r,x)
 return r
def integer(initial,lo=0,hi=1000000):return {'type':'INTEGER','min':lo,'max':hi,'initial':initial}
def boolean(initial=False):return {'type':'BOOLEAN','initial':initial}
def enum(initial,values):return {'type':'ENUM','initial':initial,'values':values}
def operation(name,guard,effects,parameters=None,events=(),outcome='success'):
 def refs(value):
  if isinstance(value,dict):return ([value['var']] if 'var' in value else [])+sum([refs(v) for v in value.values()],[])
  if isinstance(value,list):return sum([refs(v) for v in value],[])
  return []
 reads=sorted(set(refs(guard)+refs(effects)))
 return {'id':name,'parameters':parameters or {},'precondition':guard,'outcomes':[{'id':outcome,'guard':L(True),'effects':{'/'+k:v for k,v in effects.items()},'result':{},'events':list(events)}],'reads':reads, 'writes':['/'+k for k in effects], 'bindingId':name.lower(),'idempotency':{'mode':'STATE'}}
def base(name,variables,operations,invariants,goals,steps=12):
 return {'schemaVersion':1,'id':name,'version':'1.0','description':'Finite single-aggregate distributed acceptance model. Integer amounts are minor currency units. Macro capabilities are explicit lab operations.','bounds':{'maxEntities':0,'maxSteps':steps,'maxStates':10000},'variables':variables,'entities':{},'operations':operations,'constraints':[O('ge',V('captured'),V('refunded'))] if 'refunded' in variables else [L(True)],'invariants':[{'id':n,'expression':e,'oracleBindingId':n} for n,e in invariants.items()],'goals':[{'id':n,'predicate':e} for n,e in goals.items()],'coverage':{'metrics':['STATES','TRANSITIONS','OUTCOMES','TRANSITION_PAIRS','PARAMETER_CLASSES','GOALS','ORACLES'],'historyDepth':1}}
def orders():
 variables={'state':enum('NEW',['NEW','CREATED','PAID','CANCELLED']),'units':integer(0,0,3),'price':integer(0,0,100),'captured':integer(0,0,300),'refunded':integer(0,0,300),'reserved':integer(0,0,3),'paymentRetried':boolean(),'cancelRetried':boolean(),'eventDuplicated':boolean(),'events':integer(0,0,3),'applications':integer(0,0,3),'negativeChecked':boolean()}
 total=O('mul',V('units'),V('price'))
 operations=[operation('CREATE',eq('state','NEW'),{'state':L('CREATED'),'units':P('units'),'price':P('price'),'reserved':P('units'),'events':L(1),'applications':L(1)},{'units':{'type':'INTEGER','values':[1,3]},'price':{'type':'INTEGER','values':[1,100]}},['CREATED']),operation('PAY',eq('state','CREATED'),{'state':L('PAID'),'captured':total,'events':O('add',V('events'),L(1)),'applications':O('add',V('applications'),L(1))},events=['PAID']),operation('RETRY_PAY',both(eq('state','PAID'),O('not',V('paymentRetried'))),{'paymentRetried':L(True)}),operation('CANCEL',eq('state','PAID'),{'state':L('CANCELLED'),'refunded':V('captured'),'reserved':L(0),'events':O('add',V('events'),L(1)),'applications':O('add',V('applications'),L(1))},events=['CANCELLED']),operation('RETRY_CANCEL',both(eq('state','CANCELLED'),O('not',V('cancelRetried'))),{'cancelRetried':L(True)}),operation('DUPLICATE_EVENT',both(O('ne',V('state'),L('NEW')),O('not',V('eventDuplicated'))),{'eventDuplicated':L(True)}),operation('INVALID_PAY',both(eq('state','CREATED'),O('not',V('negativeChecked'))),{'negativeChecked':L(True)},outcome='rejected')]
 invariants={'orders-capture-exact':O('implies',O('in',V('state'),L(['PAID','CANCELLED'])),O('eq',V('captured'),total)),'orders-refund-exact':O('implies',eq('state','CANCELLED'),O('eq',V('refunded'),V('captured'))),'orders-reserve-release':O('implies',eq('state','CANCELLED'),eq('reserved',0)),'orders-event-dedup':O('eq',V('applications'),V('events'))}
 return base('orders-live',variables,operations,invariants,{'paid-cancel-retry':both(eq('state','CANCELLED'),V('paymentRetried'),V('cancelRetried')),'duplicate-observed':V('eventDuplicated'),'negative-observed':V('negativeChecked')},10)
def subscriptions():
 variables={'state':enum('NEW',['NEW','CREATED','ACTIVE','SUSPENDED','CANCELLED']),'price':integer(0,0,100),'captured':integer(0,0,200),'refunded':integer(0,0,200),'periods':integer(0,0,2),'plan':enum('BASIC',['BASIC','PRO']),'entitlement':boolean(),'renewed':boolean(),'renewRetried':boolean(),'suspended':boolean(),'restored':boolean(),'eventDuplicated':boolean(),'events':integer(0,0,7),'applications':integer(0,0,7),'negativeChecked':boolean()}
 def event(e):return {**e,'events':O('add',V('events'),L(1)),'applications':O('add',V('applications'),L(1))}
 operations=[operation('CREATE',eq('state','NEW'),event({'state':L('CREATED'),'price':P('price')}),{'price':{'type':'INTEGER','values':[1,100]}}),operation('ACTIVATE',eq('state','CREATED'),event({'state':L('ACTIVE'),'entitlement':L(True),'captured':V('price'),'periods':L(1)})),operation('RENEW',both(eq('state','ACTIVE'),O('not',V('renewed'))),event({'renewed':L(True),'periods':L(2),'captured':O('mul',V('price'),L(2))})),operation('RETRY_RENEW',both(eq('state','ACTIVE'),V('renewed'),O('not',V('renewRetried'))),{'renewRetried':L(True)}),operation('CHANGE_PLAN',both(eq('state','ACTIVE'),eq('plan','BASIC')),event({'plan':L('PRO')})),operation('SUSPEND',both(eq('state','ACTIVE'),O('not',V('suspended'))),event({'state':L('SUSPENDED'),'suspended':L(True),'entitlement':L(False)})),operation('RESTORE',eq('state','SUSPENDED'),event({'state':L('ACTIVE'),'restored':L(True),'entitlement':L(True)})),operation('CANCEL',eq('state','ACTIVE'),event({'state':L('CANCELLED'),'entitlement':L(False),'refunded':V('captured')})),operation('DUPLICATE_EVENT',both(O('ne',V('state'),L('NEW')),O('not',V('eventDuplicated'))),{'eventDuplicated':L(True)}),operation('INVALID_RENEW',both(eq('state','CREATED'),O('not',V('negativeChecked'))),{'negativeChecked':L(True)},outcome='rejected')]
 invariants={'subscriptions-capture-exact':O('eq',V('captured'),O('mul',V('price'),V('periods'))),'subscriptions-entitlement':O('eq',V('entitlement'),eq('state','ACTIVE')),'subscriptions-refund-exact':O('implies',eq('state','CANCELLED'),O('eq',V('refunded'),V('captured'))),'subscriptions-event-dedup':O('eq',V('applications'),V('events'))}
 return base('subscriptions-live',variables,operations,invariants,{'renew-retry-cancel':both(eq('state','CANCELLED'),V('renewRetried')),'suspend-restore':V('restored'),'plan-changed':eq('plan','PRO'),'duplicate-observed':V('eventDuplicated'),'negative-observed':V('negativeChecked')},12)
def banking():
 variables={'state':enum('NEW',['NEW','FUNDED','TRANSFERRED','CONCURRENT']),'funding':integer(0,0,100000),'debit':integer(0,0,100000),'credit':integer(0,0,100000),'transfers':integer(0,0,100),'projected':integer(0,0,100),'retried':boolean(),'ackLost':boolean(),'eventDuplicated':boolean(),'negativeChecked':boolean(),'ledgerAtomic':boolean(True),'projectedDebit':integer(0,0,100000),'projectedCredit':integer(0,0,100000)}
 operations=[operation('INIT',eq('state','NEW'),{'state':L('FUNDED'),'funding':P('funding'),'debit':P('funding'),'projectedDebit':P('funding')},{'funding':{'type':'INTEGER','values':[1000,100000]}}),operation('TRANSFER',both(eq('state','FUNDED'),eq('funding',100000)),{'state':L('TRANSFERRED'),'debit':L(99900),'credit':L(100),'transfers':L(1),'projected':L(1),'projectedDebit':L(99900),'projectedCredit':L(100)}),operation('TRANSFER_WITH_LOST_ACK',both(eq('state','FUNDED'),eq('funding',100000)),{'state':L('TRANSFERRED'),'debit':L(99900),'credit':L(100),'transfers':L(1),'projected':L(1),'projectedDebit':L(99900),'projectedCredit':L(100),'ackLost':L(True)}),operation('RETRY_SAME_KEY',both(eq('state','TRANSFERRED'),O('not',V('retried'))),{'retried':L(True)}),operation('DUPLICATE_EVENT',both(eq('state','TRANSFERRED'),O('not',V('eventDuplicated'))),{'eventDuplicated':L(True)}),operation('CONCURRENT_DEBITS',both(eq('state','FUNDED'),eq('funding',1000)),{'state':L('CONCURRENT'),'debit':L(0),'credit':L(1000),'transfers':L(10),'projected':L(10),'projectedDebit':L(0),'projectedCredit':L(1000)}),operation('INSUFFICIENT_FUNDS',both(eq('state','FUNDED'),O('not',V('negativeChecked'))),{'negativeChecked':L(True)},outcome='rejected')]
 invariants={'bank-money-conservation':O('eq',O('add',V('debit'),V('credit')),V('funding')),'bank-single-effect':O('implies',eq('state','TRANSFERRED'),eq('transfers',1)),'bank-ledger-projection':O('eq',V('transfers'),V('projected')),'bank-nonnegative':O('ge',V('debit'),L(0)),'bank-atomic-ledger':V('ledgerAtomic'),'bank-projection-balances':both(O('eq',V('debit'),V('projectedDebit')),O('eq',V('credit'),V('projectedCredit')))}
 return base('banking-live',variables,operations,invariants,{'lost-ack-retry':both(V('ackLost'),V('retried')),'same-key-retry':V('retried'),'duplicate-observed':V('eventDuplicated'),'concurrency':eq('state','CONCURRENT'),'negative-observed':V('negativeChecked')},7)
def binding(model):
 operations={};oracles={}
 for operation in model['operations']:
  name=operation['id'];body={'operation':name,'parameters':{k:{'$mf':'param','name':k} for k in operation['parameters']}}
  operations[operation['bindingId']]={'steps':[{'key':'action','template':{'component':'owned-lab','method':'POST','path':'/commands','body':body,'expectStatus':200}},{'key':'snapshot','template':{'component':'observations','method':'GET','path':'/snapshot','expectStatus':200,'await':{'path':'/body/settled','equals':True,'attempts':100,'intervalMs':20}}}],'captures':{},'normalization':[{'step':'snapshot','suffix':'recorded','rules':[{'path':'/body/metadata','mode':'ALLOW_ADDED','argument':None,'candidate':None}]}]}
 # Per-field model-derived oracles compare actual observed business facts after EVERY logical operation.
 # Stable property IDs remain independent of individual step IDs. Compound invariants are compiled separately by explicit expressions.
 def observed(expr):
  if 'var' in expr:return {'observation':{'$mf':'observation','key':'snapshot','suffix':'recorded'},'path':'/body/state'+expr['var']}
  if 'literal' in expr:return expr
  if expr['op']=='in':return {'op':'contains','args':[observed(expr['args'][1]),observed(expr['args'][0])]}
  return {'op':expr['op'],'args':[observed(x) for x in expr['args']]}
 for invariant in model['invariants']:
  oracles[invariant['id']]={'operationBindings':list(operations),'expression':observed(invariant['expression']),'requiredObservations':[{'$mf':'observation','key':'snapshot','suffix':'recorded'}]}
 # Model postconditions prevent identical-but-wrong baseline/candidate and preserve intermediate history.
 post='model-postcondition';checks=[{'op':'eq','args':[{'observation':{'$mf':'observation','key':'snapshot','suffix':'recorded'},'path':'/body/state/'+name},{'literal':{'$mf':'expected','path':'/'+name}}]} for name in model['variables']]
 expr=checks[0]
 for check in checks[1:]:expr={'op':'and','args':[expr,check]}
 model['invariants'].append({'id':post,'expression':L(True),'oracleBindingId':post})
 oracles[post]={'operationBindings':list(operations),'expression':expr,'requiredObservations':[{'$mf':'observation','key':'snapshot','suffix':'recorded'}]}
 return {'schemaVersion':1,'modelId':model['id'],'modelDigest':digest(model),'targetProfile':'workflow-v2','operations':operations,'oracles':oracles,'requiredCapabilities':['workflow-v2','owned-lab-commands','postgres-facts','kafka-facts']}
def main():
 for build in [orders,subscriptions,banking]:
  model=build();bindings=binding(model);name=model['id'];(ROOT/'models'/f'{name}.json').write_text(json.dumps(model,ensure_ascii=False,indent=2)+'\n');(ROOT/'models'/f'{name}.bindings.json').write_text(json.dumps(bindings,ensure_ascii=False,indent=2)+'\n');print(name,digest(model))
if __name__=='__main__':main()
