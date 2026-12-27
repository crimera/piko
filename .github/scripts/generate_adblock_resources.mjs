// Regenerates the code that the NewX in-app browser ad blocker takes from uBlock Origin:
// scriptlets, which filters call with "##+js(...)", and stand-ins for blocked files.
//
// Usage: node .github/scripts/generate_adblock_resources.mjs <uBlock checkout>

import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const uBlock = resolve(process.argv[2]);
const output = resolve(import.meta.dirname, '../../patches/src/main/resources/newx/adblock/resources.json');
const load = path => import(pathToFileURL(`${uBlock}/src/js/${path}`));

const { builtinScriptlets } = await load('resources/scriptlets.js');
const { default: redirects } = await load('redirect-resources.js');

const list = value => value === undefined ? [] : [value].flat();
const baseName = name => name.replace(/\.js$/, '');

const functions = {};
const scriptlets = {};
const functionNames = new Map(builtinScriptlets.map(({ name, fn }) => [name, fn.name]));
for (const { name, aliases, fn, dependencies, requiresTrust } of builtinScriptlets) {
    functions[fn.name] = {
        code: fn.toString(),
        uses: list(dependencies).map(dependency => {
            const used = functionNames.get(dependency);
            if (used === undefined) throw new Error(`${name} depends on unknown ${dependency}`);
            return used;
        }),
    };
    if (name.endsWith('.fn')) continue;
    scriptlets[baseName(name)] = {
        function: fn.name,
        aliases: list(aliases).map(baseName),
        trusted: requiresTrust === true,
    };
}

const types = {
    css: 'text/css',
    gif: 'image/gif',
    html: 'text/html',
    js: 'application/javascript',
    json: 'application/json',
    mp3: 'audio/mpeg',
    mp4: 'video/mp4',
    png: 'image/png',
    xml: 'text/xml',
};
// Other names that lists use for the same files.
const extraAliases = {
    'noop.css': ['noopcss', 'abp-resource:blank-css'],
    'noop.html': ['abp-resource:blank-html'],
    'noop.txt': ['abp-resource:blank-text'],
};
const files = {};
for (const [name, { alias, params, requiresTrust }] of redirects) {
    // These need the extension's own pages or a trusted list.
    if (params !== undefined || requiresTrust) continue;
    const data = readFileSync(`${uBlock}/src/web_accessible_resources/${name}`);
    const type = types[name.split('.').at(-1)] ?? 'text/plain';
    const isText = /^text|javascript|json/.test(type);
    files[name] = {
        type,
        aliases: [...list(alias), ...(extraAliases[name] ?? [])],
        ...(isText ? { text: data.toString('utf8') } : { base64: data.toString('base64') }),
    };
}

const commit = execFileSync('git', ['-C', uBlock, 'rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
writeFileSync(output, JSON.stringify({
    source: `https://github.com/gorhill/uBlock/tree/${commit}`,
    license: 'GPL-3.0-or-later, Copyright (C) 2014-present Raymond Hill',
    functions,
    scriptlets,
    files,
}, null, 1) + '\n');
