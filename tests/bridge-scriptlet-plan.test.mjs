import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const context=vm.createContext({});
vm.runInContext(fs.readFileSync(new URL('../android/BridgeScriptletPlan.js',import.meta.url),'utf8'),context);
const prefix="(()=>{'use strict';const scriptletGlobals=Object.create(null);\n",suffix="\n})();";
const a='function probe(x) { return x; }',b='function helper() {}';
const invocation=s=>'try {\n'+s+'\n} catch ( e ) { }\n';
context.defs=[a,b];vm.runInContext("globalThis.allowed=new Set(['probe'])",context);
function parse(body){context.wrapped=prefix+body+suffix;return JSON.parse(JSON.stringify(vm.runInContext('tvBridgeParseScriptletPlan(wrapped,defs,allowed)',context)));}
test('pinned definitions and JSON string arguments become data',()=>{
    const args=['literal','a, b','a"b','x\\y','line\nend',');alert(1);//'];
    assert.deepEqual(parse(b+'\n'+a+'\n'+invocation('probe('+args.map(x=>JSON.stringify(x)).join(', ')+')')),[{name:'probe',args}]);
});
test('unrecognized source, helper calls and executable arguments fail closed',()=>{
    for(const body of ['evil();\n',a+'\n'+a+'\n'+invocation('probe("a")'),a+'\n'+invocation('helper()'),a+'\n'+invocation('probe(alert(1))'),a+'\n'+invocation('probe({"x":1})'),a+'\n'+invocation('probe(123)'),a+'\n'+invocation('probe("x");evil()'),a+'\n'+invocation('probe("x")')+'evil();'])assert.equal(parse(body),null);
});
test('empty and bounded plans',()=>{
    assert.deepEqual(parse(''),[]);
    assert.equal(parse(a+'\n'+invocation('probe("x")').repeat(65)),null);
});
