import glob,sys,xml.etree.ElementTree as E
sys.stdout.reconfigure(encoding='utf-8')
for f in glob.glob('core/build/test-results/test/*.xml'):
    r=E.parse(f).getroot();print({k:r.get(k) for k in('tests','failures','errors','time')})
    for c in r.iter('testcase'):
        x=c.find('failure')
        print('СБОЙ' if x is not None else 'ок  ',c.get('time'),c.get('name'))
        if x is not None:print('     ','\n      '.join(l for l in x.text.splitlines()[:40] if 'carboncan' in l or 'Error' in l or 'Exception' in l))
