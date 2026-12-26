import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const context=vm.createContext({});
vm.runInContext(fs.readFileSync(new URL('../android/BridgeRustProcedural.js',import.meta.url),'utf8'),context);
const parse=(type,arg)=>JSON.parse(JSON.stringify(context.tvBridgeParseComputedCss(type,arg)));
test('computed style aliases and current uBO pseudo syntax agree',()=>{
    for(const pseudo of ['before','after']){
        const expected={pseudo:'::'+pseudo,property:'content',value:'/reklama/'};
        assert.deepEqual(parse('matches-css',pseudo+', content: /reklama/'),expected);
        assert.deepEqual(parse('matches-css-'+pseudo,'content: /reklama/'),expected);
    }
    assert.deepEqual(parse('matches-css','display: none'),{pseudo:null,property:'display',value:'none'});
});
test('invalid computed style expressions fail closed',()=>{
    for(const arg of ['first-letter, content: foo','before, content:','before, background image: x','before, color','', 'x'.repeat(513)])assert.equal(parse('matches-css',arg),null);
    assert.equal(parse('other','display: none'),null);
});
