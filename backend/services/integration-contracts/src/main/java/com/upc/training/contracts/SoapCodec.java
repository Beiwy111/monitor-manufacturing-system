package com.upc.training.contracts;
import com.upc.training.contracts.*;
import java.util.*;
import java.io.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;
public class SoapCodec {
    public static final String SOAP="http://schemas.xmlsoap.org/soap/envelope/",NS="urn:mes:training";
    public record Query(String workOrderNo,SignedQuery identity){}
    public static String request(String number,SignedQuery identity){
        Document doc=document();Element body=envelope(doc);Element operation=child(body,"GetWorkOrderTrace");child(operation,"workOrderNo").setTextContent(number);Element auth=child(operation,"identity");
        var values=new LinkedHashMap<String,String>();values.put("userId",String.valueOf(identity.userId()));values.put("username",identity.username());values.put("role",identity.role());values.put("issuedAt",String.valueOf(identity.issuedAt()));values.put("nonce",identity.nonce());values.put("purpose",identity.purpose());values.put("argumentsHash",identity.argumentsHash());values.put("traceId",identity.traceId());values.put("signature",identity.signature());values.forEach((k,v)->child(auth,k).setTextContent(v));return xml(doc);
    }
    public static Query parse(String xml){
        try{
            if(xml==null||xml.length()>64_000)throw new IllegalArgumentException("SOAP request too large");
            var doc=factory().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));Element root=doc.getDocumentElement();
            if(!SOAP.equals(root.getNamespaceURI())||!"Envelope".equals(root.getLocalName()))throw new IllegalArgumentException("SOAP 1.1 envelope required");
            Element body=direct(root,SOAP,"Body"),request=direct(body,NS,"GetWorkOrderTrace"),auth=direct(request,NS,"identity");
            String number=text(request,"workOrderNo");var identity=new SignedQuery(Long.parseLong(text(auth,"userId")),text(auth,"username"),text(auth,"role"),Long.parseLong(text(auth,"issuedAt")),text(auth,"nonce"),text(auth,"purpose"),text(auth,"argumentsHash"),text(auth,"traceId"),text(auth,"signature"));return new Query(number,identity);
        }catch(Exception e){throw new IllegalArgumentException("Invalid SOAP trace request",e);}
    }
    public static String response(Map<String,Object> data){
        Document doc=document();Element result=child(envelope(doc),"GetWorkOrderTraceResponse");
        data.forEach((key,value)->append(result,key,value));return xml(doc);
    }
    @SuppressWarnings("unchecked") public static Map<String,Object> readResponse(String xml)throws QueryAccessException {
        try{
            if(xml.length()>2_000_000)throw new IllegalArgumentException("SOAP result too large");
            var doc=factory().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));Element body=direct(doc.getDocumentElement(),SOAP,"Body");
            var faults=body.getElementsByTagNameNS(SOAP,"Fault");
            if(faults.getLength()>0){var codes=body.getElementsByTagNameNS(NS,"businessCode");int code=codes.getLength()==1?Integer.parseInt(codes.item(0).getTextContent()):503;var message=body.getElementsByTagName("faultstring");throw new QueryAccessException(code,message.getLength()==1?message.item(0).getTextContent():"追溯查询失败");}
            return (Map<String,Object>)value(direct(body,NS,"GetWorkOrderTraceResponse"));
        }catch(QueryAccessException e){throw e;}catch(Exception e){throw new QueryAccessException(503,"追溯服务返回了无效响应");}
    }
    private static Object value(Element element){
        boolean list=Set.of("reports","inspections","receipts").contains(element.getLocalName());var values=new ArrayList<Object>();var map=new LinkedHashMap<String,Object>();
        for(Node child=element.getFirstChild();child!=null;child=child.getNextSibling())if(child instanceof Element e){if(list)values.add(value(e));else map.put(e.getLocalName(),value(e));}
        if(list)return values;return map.isEmpty()?element.getTextContent():map;
    }
    public static String fault(int code,String message){Document doc=document();Element fault=doc.createElementNS(SOAP,"soap:Fault");envelope(doc).appendChild(fault);fault.appendChild(doc.createElement("faultcode")).setTextContent(code>=500?"soap:Server":"soap:Client");fault.appendChild(doc.createElement("faultstring")).setTextContent(message);Element detail=doc.createElement("detail");fault.appendChild(detail);child(detail,"businessCode").setTextContent(String.valueOf(code));return xml(doc);}
    private static void append(Element parent,String key,Object value){Element element=child(parent,key);if(value instanceof Map<?,?> map)map.forEach((k,v)->append(element,String.valueOf(k),v));else if(value instanceof List<?> list)list.forEach(v->append(element,"item",v));else if(value!=null)element.setTextContent(String.valueOf(value));}
    private static String text(Element parent,String name){String value=direct(parent,NS,name).getTextContent();if(value.length()>500)throw new IllegalArgumentException("SOAP field too large");return value;}
    private static Element direct(Element parent,String namespace,String name){Element found=null;for(Node node=parent.getFirstChild();node!=null;node=node.getNextSibling())if(node instanceof Element e&&namespace.equals(e.getNamespaceURI())&&name.equals(e.getLocalName())){if(found!=null)throw new IllegalArgumentException("Duplicate SOAP field");found=e;}if(found==null)throw new IllegalArgumentException("Missing SOAP field");return found;}
    private static DocumentBuilderFactory factory()throws Exception{var factory=DocumentBuilderFactory.newInstance();factory.setNamespaceAware(true);factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);factory.setFeature("http://xml.org/sax/features/external-general-entities",false);factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");factory.setXIncludeAware(false);factory.setExpandEntityReferences(false);return factory;}
    private static Document document(){try{return factory().newDocumentBuilder().newDocument();}catch(Exception e){throw new IllegalStateException(e);}}
    private static Element envelope(Document doc){Element envelope=doc.createElementNS(SOAP,"soap:Envelope");doc.appendChild(envelope);Element body=doc.createElementNS(SOAP,"soap:Body");envelope.appendChild(body);return body;}
    private static Element child(Element parent,String name){Element element=parent.getOwnerDocument().createElementNS(NS,"mes:"+name);parent.appendChild(element);return element;}
    private static String xml(Document doc){try{var factory=TransformerFactory.newInstance();factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET,"");var transformer=factory.newTransformer();transformer.setOutputProperty(OutputKeys.ENCODING,"UTF-8");var out=new StringWriter();transformer.transform(new DOMSource(doc),new StreamResult(out));return out.toString();}catch(Exception e){throw new IllegalStateException(e);}}
}
