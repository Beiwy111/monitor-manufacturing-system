"""Generate an external Maven build; preserve the original backend/target and helper builds."""
import argparse,json,xml.etree.ElementTree as ET
from pathlib import Path
def main():
    p=argparse.ArgumentParser();p.add_argument('--stage',type=Path,required=True);a=p.parse_args();root=Path(__file__).resolve().parents[2];stage=a.stage.resolve();cfg=json.loads((stage/'stack-private.json').read_text());assert cfg['project']=='mes-training-20261130' and root not in stage.parents
    ET.register_namespace('','http://maven.apache.org/POM/4.0.0');ns={'m':'http://maven.apache.org/POM/4.0.0'};tag=lambda n:'{'+ns['m']+'}'+n;tree=ET.parse(root/'backend/pom.xml');build=tree.getroot().find('m:build',ns)
    def field(parent,name,value):
        node=parent.find('m:'+name,ns)
        if node is None:node=ET.SubElement(parent,tag(name))
        node.text=str(value).replace('\\','/')
    field(build,'directory',stage/'checks/backend');field(build,'sourceDirectory',root/'backend/src/main/java');field(build,'testSourceDirectory',root/'backend/src/test/java');resources=build.find('m:resources',ns)
    if resources is None:resources=ET.SubElement(build,tag('resources'))
    else:resources.clear()
    resource=ET.SubElement(resources,tag('resource'));field(resource,'directory',root/'backend/src/main/resources');(stage/'checks').mkdir(exist_ok=True);tree.write(stage/'checks/pom.xml',encoding='utf-8',xml_declaration=True);print(json.dumps({'externalMavenPrepared':True,'originalTargetUntouched':True}))
if __name__=='__main__':main()
